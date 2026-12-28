-- Reuse the V1 transaction timestamp trigger without rewriting existing rows.

CREATE TRIGGER budget_periods_updated_at_trigger
    BEFORE UPDATE ON public.budget_periods
    FOR EACH ROW EXECUTE FUNCTION public.update_updated_at_column();

CREATE TRIGGER budgets_updated_at_trigger
    BEFORE UPDATE ON public.budgets
    FOR EACH ROW EXECUTE FUNCTION public.update_updated_at_column();

CREATE TRIGGER categories_updated_at_trigger
    BEFORE UPDATE ON public.categories
    FOR EACH ROW EXECUTE FUNCTION public.update_updated_at_column();

CREATE TRIGGER expense_shares_updated_at_trigger
    BEFORE UPDATE ON public.expense_shares
    FOR EACH ROW EXECUTE FUNCTION public.update_updated_at_column();

CREATE TRIGGER expenses_updated_at_trigger
    BEFORE UPDATE ON public.expenses
    FOR EACH ROW EXECUTE FUNCTION public.update_updated_at_column();

CREATE TRIGGER group_members_updated_at_trigger
    BEFORE UPDATE ON public.group_members
    FOR EACH ROW EXECUTE FUNCTION public.update_updated_at_column();

CREATE TRIGGER groups_updated_at_trigger
    BEFORE UPDATE ON public.groups
    FOR EACH ROW EXECUTE FUNCTION public.update_updated_at_column();

CREATE TRIGGER incomes_updated_at_trigger
    BEFORE UPDATE ON public.incomes
    FOR EACH ROW EXECUTE FUNCTION public.update_updated_at_column();

CREATE TRIGGER settlements_updated_at_trigger
    BEFORE UPDATE ON public.settlements
    FOR EACH ROW EXECUTE FUNCTION public.update_updated_at_column();

CREATE TRIGGER wallets_updated_at_trigger
    BEFORE UPDATE ON public.wallets
    FOR EACH ROW EXECUTE FUNCTION public.update_updated_at_column();
