\set ON_ERROR_STOP on
BEGIN;
SET LOCAL TIME ZONE 'UTC';
CREATE EXTENSION IF NOT EXISTS pg_stat_statements;
CREATE TEMP TABLE fixture ON COMMIT DROP AS
SELECT payer.id AS owner, debtor.id AS debtor, w.id AS wallet, dw.id AS debtor_wallet,
       c.id AS category, date_trunc('month', CURRENT_TIMESTAMP) AS month_start
FROM users payer
JOIN wallets w ON w.user_id = payer.id AND w.wallet_name = 'Cash'
CROSS JOIN users debtor
JOIN wallets dw ON dw.user_id = debtor.id AND dw.wallet_name = 'Cash'
CROSS JOIN categories c
WHERE payer.username = 'benchmark_owner' AND debtor.username = 'benchmark_debtor'
  AND c.is_system AND c.name = 'Food';
DO $$ BEGIN
  IF (SELECT count(*) FROM fixture) <> 1 THEN RAISE EXCEPTION 'Expected two benchmark accounts and their default wallets'; END IF;
END $$;

INSERT INTO groups (id, creator_id, group_name)
SELECT md5('benchmark group')::uuid, owner, 'Benchmark group' FROM fixture
ON CONFLICT DO NOTHING;
INSERT INTO group_members (group_id, user_id)
SELECT md5('benchmark group')::uuid, actor FROM fixture, LATERAL (VALUES (owner), (debtor)) AS u(actor)
ON CONFLICT DO NOTHING;
INSERT INTO budget_periods (id, user_id, start_date, end_date)
SELECT md5('benchmark period')::uuid, owner, month_start::date,
       (month_start + interval '1 month - 1 day')::date FROM fixture
ON CONFLICT DO NOTHING;
INSERT INTO budgets (id, user_id, category_id, budget_limit, budget_period_id)
SELECT md5('benchmark budget ' || kind)::uuid, owner, cat, 900000, md5('benchmark period')::uuid
FROM fixture, LATERAL (VALUES ('overall', NULL::uuid), ('food', category)) AS b(kind, cat)
ON CONFLICT DO NOTHING;

INSERT INTO incomes (id, user_id, wallet_id, source, amount, income_at)
SELECT md5('benchmark income ' || n)::uuid, owner, wallet, 'Benchmark payroll ' || n,
       50.15, month_start + n * interval '1 second'
FROM fixture, generate_series(1, :rows) AS n ON CONFLICT DO NOTHING;
INSERT INTO incomes (id, user_id, wallet_id, source, amount, income_at)
SELECT md5('benchmark debtor funding')::uuid, debtor, debtor_wallet, 'Benchmark funding',
       900000, month_start FROM fixture ON CONFLICT DO NOTHING;
INSERT INTO expenses (id, user_id, wallet_id, category_id, title, amount, expense_at, status)
SELECT md5('benchmark expense ' || n)::uuid, owner, wallet, category,
       'Benchmark meal ' || n, 20.00, month_start + n * interval '1 second',
       CASE WHEN n % 7 = 0 AND n % 10 <> 0 THEN 'VOIDED' ELSE 'ACTIVE' END
FROM fixture, generate_series(1, :rows) AS n ON CONFLICT DO NOTHING;
INSERT INTO expense_shares (id, expense_id, user_id, original_amount, remaining_amount, status, group_id)
SELECT md5('benchmark share ' || n)::uuid, md5('benchmark expense ' || n)::uuid, debtor, 10,
       CASE WHEN n % 40 = 0 THEN 0 WHEN n % 20 = 0 THEN 5 ELSE 10 END,
       CASE WHEN n % 40 = 0 THEN 'SETTLED' ELSE 'PENDING' END, md5('benchmark group')::uuid
FROM fixture, generate_series(10, :rows, 10) AS n ON CONFLICT DO NOTHING;
INSERT INTO settlements (id, expense_share_id, payer_id, receiver_id, amount, settled_at, category_id, wallet_id)
SELECT md5('benchmark settlement ' || n)::uuid, md5('benchmark share ' || n)::uuid, debtor, owner,
       CASE WHEN n % 40 = 0 THEN 10 ELSE 5 END, month_start + (n + 1) * interval '1 second',
       category, debtor_wallet
FROM fixture, generate_series(20, :rows, 20) AS n ON CONFLICT DO NOTHING;
INSERT INTO notifications (id, recipient_id, type, title, message, reference_id, is_read, created_at)
SELECT md5('benchmark notification ' || n)::uuid, owner, 'SETTLEMENT_RECEIVED', 'Benchmark settlement',
       'Synthetic settlement notification', md5('benchmark settlement ' || n)::uuid, n % 40 = 0,
       month_start + (n + 1) * interval '1 second'
FROM fixture, generate_series(20, :rows, 20) AS n ON CONFLICT DO NOTHING;

-- Settlements debit the debtor wallet only, as in the application.
UPDATE wallets w SET current_balance =
    COALESCE((SELECT sum(i.amount) FROM incomes i WHERE i.wallet_id = w.id), 0)
    - COALESCE((SELECT sum(e.amount) FROM expenses e WHERE e.wallet_id = w.id AND e.status = 'ACTIVE'), 0)
    - COALESCE((SELECT sum(s.amount) FROM settlements s WHERE s.wallet_id = w.id), 0)
FROM fixture f WHERE w.id IN (f.wallet, f.debtor_wallet);
-- Reconcile share state independently from the amount calculation above.
DO $$ BEGIN
  IF EXISTS (
    SELECT 1 FROM expense_shares es
    LEFT JOIN settlements s ON s.expense_share_id = es.id
    GROUP BY es.id
    HAVING es.original_amount - COALESCE(sum(s.amount), 0) <> es.remaining_amount
        OR (es.remaining_amount = 0) <> (es.status = 'SETTLED')
  ) THEN RAISE EXCEPTION 'Share reconciliation failed'; END IF;
END $$;
COMMIT;
ANALYZE;
SELECT json_build_object('users',(SELECT count(*) FROM users),
  'wallets',(SELECT count(*) FROM wallets),'expenses',(SELECT count(*) FROM expenses),
  'incomes',(SELECT count(*) FROM incomes),'categories',(SELECT count(*) FROM categories),
  'budgets',(SELECT count(*) FROM budgets),'groups',(SELECT count(*) FROM groups),
  'shares',(SELECT count(*) FROM expense_shares),'settlements',(SELECT count(*) FROM settlements),
  'notifications',(SELECT count(*) FROM notifications));
