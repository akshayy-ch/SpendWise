import http from "k6/http";
import { check } from "k6";
import { Counter, Trend } from "k6/metrics";
import exec from "k6/execution";

const routes = [
  ["wallets", "/wallets/getWallets"],
  ["expenses", "/expenses/getExpenses?size=20"],
  ["income", "/incomes/getIncome?size=20"],
  ["expenseSearch", "/expenses/getExpenses?search=meal&status=ACTIVE&categoryName=Food&walletName=Cash&size=20"],
  ["incomeSearch", "/incomes/getIncome?source=payroll&size=20"],
  ["expenseOffset", "/expenses/getExpenses?page=" + (__ENV.BENCH_PAGE || 10) + "&size=20"],
  ["monthlySpend", "/analytics/spent-this-month"],
  ["categories", "/analytics/spending-by-category"],
  ["budget", "/analytics/budget-remaining"],
  ["groups", "/groups/my"],
  ["outstanding", "/analytics/you-are-owed"],
  ["settlements", "/settlements/my?size=20"],
  ["notifications", "/notifications?size=20"],
];
const selected = __ENV.BENCH_ROUTE
  ? routes.filter(([name]) => name === __ENV.BENCH_ROUTE)
  : routes;
if (!selected.length) throw new Error("Unknown benchmark route");
const durations = Object.fromEntries(selected.map(([name]) => [name, new Trend("route_" + name, true)]));
const failures = new Counter("failed_responses");
const successes = new Counter("successful_responses");
export const options = {
  vus: Number(__ENV.BENCH_VUS || 1),
  duration: __ENV.BENCH_DURATION || "10s",
  summaryTrendStats: ["med", "p(95)", "p(99)"],
  discardResponseBodies: true,
  thresholds: { http_req_failed: ["rate==0", { threshold: "rate<0.10", abortOnFail: true, delayAbortEval: "2s" }] },
};
export default function () {
  const target = __ENV.BENCH_URL;
  if (!/^http:\/\/backend:8080$/.test(target)) throw new Error("Use the isolated Compose backend service");
  const [name, path] = selected[(exec.vu.idInTest - 1 + exec.vu.iterationInScenario) % selected.length];
  const response = http.get(target + "/api" + path, {
    headers: { Authorization: "Bearer " + __ENV.BENCH_TOKEN },
    tags: { name },
    timeout: "10s",
  });
  const ok = check(response, { "expected HTTP 200": r => r.status === 200 });
  successes.add(ok ? 1 : 0);
  failures.add(ok ? 0 : 1);
  durations[name].add(response.timings.duration);
}
export function handleSummary(data) {
  const values = name => data.metrics[name]?.values || {};
  return { stdout: JSON.stringify({
    requests: values("http_reqs"), duration: values("http_req_duration"),
    successes: values("successful_responses").count || 0, failures: values("failed_responses").count || 0,
    errorRate: values("http_req_failed").rate,
    routes: Object.fromEntries(selected.map(([name]) => [name, values("route_" + name)])),
  }) + "\n" };
}
