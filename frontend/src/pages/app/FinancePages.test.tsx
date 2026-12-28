import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { analyticsApi } from "../../api/analyticsApi";
import { budgetApi } from "../../api/budgetApi";
import { categoryApi } from "../../api/categoryApi";
import { expenseApi } from "../../api/expenseApi";
import { incomeApi } from "../../api/incomeApi";
import { notificationApi } from "../../api/notificationApi";
import { sharedFinanceApi } from "../../api/sharedFinanceApi";
import { walletApi } from "../../api/walletApi";
import AnalyticsPage from "./AnalyticsPage";
import BudgetsPage from "./BudgetsPage";
import CategoriesPage from "./CategoriesPage";
import ExpensesPage from "./ExpensesPage";
import IncomePage from "./IncomePage";
import NotificationsPage from "./NotificationsPage";
import SharedPage from "./SharedPage";
import WalletsPage from "./WalletsPage";

vi.mock("../../api/analyticsApi");
vi.mock("../../api/budgetApi");
vi.mock("../../api/categoryApi");
vi.mock("../../api/expenseApi");
vi.mock("../../api/incomeApi");
vi.mock("../../api/notificationApi");
vi.mock("../../api/sharedFinanceApi");
vi.mock("../../api/walletApi");

const date = "2024-04-10T12:00:00Z";
const cash = { walletName: "Cash", username: "fixture", type: "CASH",
  status: "ACTIVE", currentBalance: 89.75, createdAt: date };
const food = { name: "Food", icon: "food", system: true };
const page = <T,>(content: T[], number = 0, totalPages = 1) => ({
  content, page: number, size: 10, totalElements: content.length,
  totalPages, first: number === 0, last: number >= totalPages - 1,
});

beforeEach(() => {
  vi.mocked(walletApi.getWallets).mockResolvedValue([cash]);
  vi.mocked(categoryApi.getCategories).mockResolvedValue([food]);
  vi.mocked(expenseApi.getExpenses).mockResolvedValue(page([]));
  vi.mocked(incomeApi.getIncome).mockResolvedValue(page([]));
});
afterEach(() => {
  cleanup();
  vi.resetAllMocks();
});

describe("expense and income workflows", () => {
  it("shows loading before an empty income result", async () => {
    let complete!: (result: ReturnType<typeof page<never>>) => void;
    vi.mocked(incomeApi.getIncome).mockReturnValue(new Promise(resolve => { complete = resolve; }));
    const { container } = render(<IncomePage />);
    expect(container.querySelector(".expense-skeleton")).not.toBeNull();
    expect(screen.queryByText("No income found")).toBeNull();
    complete(page([]));
    expect(await screen.findByText("No income found")).toBeTruthy();
  });

  it("retries a failed expense request and displays the empty list", async () => {
    vi.mocked(expenseApi.getExpenses).mockRejectedValueOnce(new Error("offline"));
    render(<ExpensesPage />);
    const retry = await screen.findByRole("button", { name: "Retry" });
    await userEvent.click(retry);
    expect(await screen.findByText("No expenses found")).toBeTruthy();
    expect(expenseApi.getExpenses).toHaveBeenCalledTimes(2);
  });

  it("fetches the next page once and re-submitting the same search reloads page one", async () => {
    vi.mocked(incomeApi.getIncome).mockImplementation(async (_filters, number = 0) =>
      page([{ source: number === 0 ? "Salary first" : "Salary next", walletName: "Cash",
        amount: 20, incomeAt: date }], number, 2));
    render(<IncomePage />);
    const input = screen.getByPlaceholderText("Search income sources...");
    await userEvent.type(input, "Salary");
    await userEvent.click(screen.getByRole("button", { name: "Search" }));
    await waitFor(() => expect(incomeApi.getIncome).toHaveBeenLastCalledWith(
      expect.objectContaining({ source: "Salary" }), 0));
    const pager = screen.getByText("Page 1 of 2").parentElement!;
    const next = pager.querySelectorAll("button")[1];
    await userEvent.click(next);
    expect(await screen.findByText("Salary next")).toBeTruthy();
    expect(incomeApi.getIncome).toHaveBeenCalledTimes(3);
    await userEvent.click(screen.getByRole("button", { name: "Search" }));
    expect(await screen.findByText("Salary first")).toBeTruthy();
    expect(incomeApi.getIncome).toHaveBeenCalledTimes(4);
  });

  it.each([
    { label: "expense", Component: ExpensesPage, field: "Title", submit: expenseApi.createExpense },
    { label: "income", Component: IncomePage, field: "Source", submit: incomeApi.createIncome },
  ])("validates and submits a $label only once", async ({ label, Component, field, submit }) => {
    const actor = userEvent.setup();
    let finish!: () => void;
    vi.mocked(submit).mockImplementation(() => new Promise(resolve => { finish = () => resolve(undefined); }));
    render(<Component />);
    await actor.click(screen.getByRole("button", { name: "Add " + label }));
    await screen.findByRole("option", { name: /Cash/ });
    const button = screen.getByRole("button", { name: "Create " + label });
    await actor.click(button);
    expect(submit).not.toHaveBeenCalled();
    await actor.type(screen.getByLabelText(field), "Test transaction");
    await actor.type(screen.getByLabelText("Amount"), "10.25");
    await actor.dblClick(button);
    expect(submit).toHaveBeenCalledTimes(1);
    expect(submit).toHaveBeenCalledWith(expect.objectContaining({ amount: 10.25, walletName: "Cash" }));
    finish();
    await waitFor(() => expect(screen.queryByRole("button", { name: "Create " + label })).toBeNull());
  });
});

it("reloads categories once when the filter changes", async () => {
  render(<CategoriesPage />);
  await screen.findByText("Food");
  vi.mocked(categoryApi.getCategories).mockResolvedValue([{ name: "Commute", system: false, icon: "bus" }]);
  await userEvent.selectOptions(screen.getByRole("combobox"), "CUSTOM");
  expect(await screen.findByText("Commute")).toBeTruthy();
  expect(categoryApi.getCategories).toHaveBeenLastCalledWith("CUSTOM");
  expect(categoryApi.getCategories).toHaveBeenCalledTimes(2);
});

it("shows a persisted wallet balance", async () => {
  render(<WalletsPage />);
  expect(await screen.findByText("Cash")).toBeTruthy();
  expect(screen.getAllByText(/89\.75/).length).toBeGreaterThan(0);
});

it("shows an overall-only budget without inventing category limits", async () => {
  vi.mocked(budgetApi.getCurrent).mockResolvedValue({ id: "budget", overallBudget: 100,
    startDate: "2024-04-01", endDate: "2024-04-30", categoryBudgets: [] });
  render(<BudgetsPage />);
  expect(await screen.findByText("No category budgets")).toBeTruthy();
  expect(screen.getByText(/₹100/)).toBeTruthy();
});

it("retains voided share history when switching tabs without making it payable", async () => {
  vi.mocked(sharedFinanceApi.getMyShares).mockResolvedValue([{ id: "share", expenseId: "expense",
    expenseTitle: "Historical dinner", originalAmount: 20, remainingAmount: 20, status: "PENDING",
    expenseStatus: "VOIDED", groupId: "group", groupName: "Dinner group", receiverId: "owner", percentage: 50 }]);
  vi.mocked(sharedFinanceApi.getMySettlements).mockResolvedValue(page([]));
  render(<SharedPage />);
  expect(await screen.findByText("Unpaid at void")).toBeTruthy();
  expect(screen.queryByRole("button", { name: "Settle" })).toBeNull();
  await userEvent.click(screen.getByRole("button", { name: "Settlements" }));
  expect(await screen.findByText("No settlements")).toBeTruthy();
  expect(sharedFinanceApi.getMySettlements).toHaveBeenCalledTimes(1);
  await userEvent.click(screen.getByRole("button", { name: "My shares" }));
  expect(await screen.findByText("Historical dinner")).toBeTruthy();
  expect(sharedFinanceApi.getMyShares).toHaveBeenCalledTimes(2);
});

it("shows notifications and queries the selected read filter", async () => {
  vi.mocked(notificationApi.get).mockResolvedValueOnce(page([{
    id: "notification", title: "Settlement received", message: "A payment was recorded",
    type: "SETTLEMENT_RECEIVED", createdAt: date, isRead: false, referenceId: null,
  }])).mockResolvedValue(page([]));
  vi.mocked(notificationApi.unreadCount).mockResolvedValue(1);
  render(<NotificationsPage />);
  expect(await screen.findByText("Settlement received")).toBeTruthy();
  await userEvent.click(screen.getByRole("button", { name: /^Read$/ }));
  expect(await screen.findByText("No notifications match this filter.")).toBeTruthy();
  expect(notificationApi.get).toHaveBeenLastCalledWith(0, 10, false);
});

it("renders analytics amounts and budget utilization from the API", async () => {
  vi.mocked(analyticsApi.getSpentThisMonth).mockResolvedValue(32.02);
  vi.mocked(analyticsApi.getBudgetRemaining).mockResolvedValue(67.98);
  vi.mocked(analyticsApi.getYouOwe).mockResolvedValue(8.01);
  vi.mocked(analyticsApi.getYouAreOwed).mockResolvedValue(12);
  vi.mocked(analyticsApi.getSpendingByCategory).mockResolvedValue([
    { budgetId: "food", categoryName: "Food", spent: 25, budget: 100 },
  ]);
  vi.mocked(analyticsApi.getRecentActivity).mockResolvedValue([]);
  vi.mocked(analyticsApi.getOpenGroups).mockResolvedValue([]);
  render(<AnalyticsPage />);
  expect(await screen.findByText(/₹32\.02/)).toBeTruthy();
  expect(screen.getByText(/₹67\.98/)).toBeTruthy();
  expect(screen.getByText("Food")).toBeTruthy();
  expect(screen.getByText("25%")).toBeTruthy();
});
