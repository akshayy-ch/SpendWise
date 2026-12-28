\set ON_ERROR_STOP on
SET TIME ZONE 'UTC';
SELECT id AS owner FROM users WHERE username = 'benchmark_owner' \gset
SELECT id AS debtor FROM users WHERE username = 'benchmark_debtor' \gset
SELECT date_trunc('month', now()) AS start_at, date_trunc('month', now()) + interval '1 month' AS end_at \gset
\echo Expense first page
EXPLAIN (ANALYZE, BUFFERS) SELECT * FROM expenses WHERE user_id=:'owner' ORDER BY expense_at DESC,id DESC LIMIT 20;
\echo Expense deep offset
EXPLAIN (ANALYZE, BUFFERS) SELECT * FROM expenses WHERE user_id=:'owner' ORDER BY expense_at DESC,id DESC LIMIT 20 OFFSET :deep;
\echo Expense combined count
EXPLAIN (ANALYZE, BUFFERS) SELECT count(*) FROM expenses e JOIN wallets w ON e.wallet_id=w.id JOIN categories c ON e.category_id=c.id
WHERE e.user_id=:'owner' AND e.status='ACTIVE' AND lower(e.title) LIKE '%meal%' AND e.expense_at>=:'start_at' AND e.expense_at<:'end_at' AND w.wallet_name='Cash' AND c.name='Food';
\echo Income search
EXPLAIN (ANALYZE, BUFFERS) SELECT * FROM incomes WHERE user_id=:'owner' AND lower(source) LIKE '%payroll%'
AND income_at>=:'start_at' AND income_at<:'end_at' ORDER BY income_at DESC,id DESC LIMIT 20;
\echo Category expense aggregation
EXPLAIN (ANALYZE, BUFFERS) SELECT c.name,sum(e.amount) FROM expenses e JOIN categories c ON c.id=e.category_id
WHERE e.user_id=:'owner' AND e.status='ACTIVE' AND e.expense_at>=:'start_at' AND e.expense_at<:'end_at' GROUP BY c.name;
\echo Category share aggregation
EXPLAIN (ANALYZE, BUFFERS) SELECT c.name,sum(es.original_amount-es.remaining_amount) FROM expense_shares es
JOIN expenses e ON e.id=es.expense_id JOIN categories c ON c.id=e.category_id
WHERE e.user_id=:'owner' AND e.status='ACTIVE' AND e.expense_at>=:'start_at' AND e.expense_at<:'end_at' GROUP BY c.name;
\echo Group outstanding shares
EXPLAIN (ANALYZE, BUFFERS) SELECT es.group_id,count(*) FROM expense_shares es JOIN expenses e ON e.id=es.expense_id
WHERE es.user_id=:'debtor' AND es.remaining_amount>0 AND e.status='ACTIVE' GROUP BY es.group_id;
\echo Notifications
EXPLAIN (ANALYZE, BUFFERS) SELECT * FROM notifications WHERE recipient_id=:'owner' AND is_read=false ORDER BY created_at DESC,id DESC LIMIT 20;
\echo Token indexes and constraint ownership
SELECT ci.relname,i.indisunique,co.conname,pg_get_indexdef(i.indexrelid)
FROM pg_index i JOIN pg_class ci ON ci.oid=i.indexrelid LEFT JOIN pg_constraint co ON co.conindid=i.indexrelid
WHERE i.indrelid='email_verification_tokens'::regclass ORDER BY ci.relname;
