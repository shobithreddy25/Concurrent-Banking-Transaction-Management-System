import { useState, useEffect, useRef, FormEvent } from "react";
import { createRoot } from "react-dom/client";
import {
  Landmark,
  ArrowUpRight,
  ArrowDownLeft,
  Wallet,
  LayoutDashboard,
  History,
  ShieldCheck,
  Activity,
  LogOut,
  User,
  ArrowLeftRight,
  ChartPie,
  Users,
  FileText,
  Download,
  ChevronRight,
  Plus,
  LockKeyhole,
} from "lucide-react";
import {
  ResponsiveContainer,
  PieChart,
  Pie,
  Cell,
  Tooltip,
  BarChart,
  Bar,
  XAxis,
  YAxis,
  CartesianGrid,
} from "recharts";
import { api, session, logout } from "./api";
import "./style.css";

type Row = Record<string, any>;
const money = (n: number | string) =>
  Number(n).toLocaleString("en-IN", { style: "currency", currency: "INR" });
const date = (t: string) =>
  new Date(t).toLocaleString("en-GB", {
    day: "numeric",
    month: "short",
    hour: "2-digit",
    minute: "2-digit",
  });
const errorText = (e: any) =>
  e.response?.data?.message ||
  e.response?.data?.reason ||
  e.message ||
  "Request failed";
const title = (s: string) => s[0] + s.slice(1).toLowerCase();
const brand = (
  <div className="brand">
    <span>
      <Landmark size={22} />
    </span>
    BankSync
  </div>
);
const views = {
  Overview: LayoutDashboard,
  Accounts: Wallet,
  Transfer: ArrowLeftRight,
  Cash: Landmark,
  History,
  Analytics: ChartPie,
  Customers: Users,
  Alerts: ShieldCheck,
  Performance: Activity,
  Audit: FileText,
  Profile: User,
};
type Page = keyof typeof views;
function App() {
  const [mode, setMode] = useState("Welcome"),
    [user, setUser] = useState<Row>(),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false);
  async function login(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const { name, email, password } = Object.fromEntries(
      new FormData(e.currentTarget),
    );
    try {
      session(
        (
          await api.post(
            "/auth/" + (name ? "register" : "login"),
            name
              ? { name, credentials: { email, password } }
              : { email, password },
          )
        ).data,
      );
      setUser((await api.get("/me")).data);
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }
  if (user) return <Desk user={user} update={setUser} />;
  return (
    <main className="welcome">
      <div>
        {brand}
        <div className="eyebrow mt-20">Virtual banking • INR</div>
        <h1>
          Banking in
          <br />
          real time.
        </h1>
        <p>
          Move virtual funds, follow every ledger entry and explore how
          concurrent transfers settle.
        </p>
      </div>
      <section>
        <LockKeyhole className="text-teal-600 mb-6" size={32} />
        {mode === "Welcome" ? (
          <>
            <h2>Explore BankSync</h2>
            <p>
              Use a demo account or create a personal workspace. All balances
              are simulated.
            </p>
            <button onClick={() => setMode("Sign in")}>
              Sign in <ArrowUpRight />
            </button>
            <button className="light" onClick={() => setMode("Register")}>
              Create account
            </button>
          </>
        ) : (
          <form onSubmit={login}>
            <h2>{mode}</h2>
            {mode === "Register" && (
              <label>
                Full name
                <input name="name" required maxLength={80} />
              </label>
            )}
            <label>
              Email
              <input type="email" name="email" required />
            </label>
            <label>
              Password
              <input
                type="password"
                name="password"
                placeholder="At least 10 characters"
                minLength={10}
                required
              />
            </label>
            <button disabled={busy}>{busy ? "Connecting…" : mode}</button>
            <button
              type="button"
              className="light"
              onClick={() => {
                setError("");
                setMode(mode === "Register" ? "Sign in" : "Register");
              }}
            >
              {mode === "Register" ? "Sign in instead" : "Create account"}
            </button>
            {error && <p role="alert">{error}</p>}
          </form>
        )}
      </section>
    </main>
  );
}
function Desk({ user, update }: { user: Row; update: (r: Row) => void }) {
  const admin = user.role === "ADMIN",
    base = admin ? "/admin" : "";
  const [page, go] = useState<Page>("Overview"),
    [data, set] = useState<Row>({}),
    [note, tell] = useState(""),
    [loading, load] = useState(false),
    [busy, work] = useState(false);
  const [filters, filter] = useState({
      kind: "",
      number: "",
      status: "",
      oldest: false,
      page: 0,
    }),
    [detail, show] = useState<Row>(),
    [version, reload] = useState(0);
  const [cash, select] = useState("DEPOSIT");
  const key = useRef({ body: "", id: "" });
  const pages: Page[] = admin
    ? ["Overview", "Accounts", "History", "Alerts", "Performance"]
    : ["Overview", "Accounts", "Transfer", "Cash", "History"];
  useEffect(() => {
    if (note) {
      const t = setTimeout(() => tell(""), 6500);
      return () => clearTimeout(t);
    }
  }, [note]);
  useEffect(() => {
    let live = true;
    load(true);
    const names = admin
      ? [
          "accounts",
          "customers",
          "stats",
          "alerts",
          "benchmarks",
          "transactions",
        ]
      : ["accounts", "transactions"];
    Promise.all(
      names.map(async (n) => [
        n,
        (
          await api.get(base + "/" + n, {
            params: n === "transactions" && page === "History" ? filters : {},
          })
        ).data,
      ]),
    )
      .then((entries) => {
        if (live) set(Object.fromEntries(entries));
      })
      .catch((e) => {
        if (live) tell(errorText(e));
      })
      .finally(() => {
        if (live) load(false);
      });
    return () => {
      live = false;
    };
  }, [page, filters, version]);
  async function act(
    fn: () => Promise<any>,
    message: string,
    confirmText?: string,
  ) {
    if (busy || (confirmText && !confirm(confirmText))) return;
    work(true);
    try {
      const r = await fn();
      tell(
        r?.data?.reason || message + (r?.data?.ref ? " · " + r.data.ref : ""),
      );
    } catch (e: any) {
      tell(errorText(e));
      if (e.response?.status === 422) key.current.body = "";
    } finally {
      work(false);
      reload((v) => v + 1);
    }
  }
  const accounts: Row[] = data.accounts || [],
    active = accounts.filter((a) => a.state === "ACTIVE"),
    tx: Row[] = data.transactions || [],
    runs: Row[] = data.benchmarks || [];
  const own = (n: string) => accounts.some((a) => a.number === n);
  const owner = (a: Row) =>
    data.customers?.find((u: Row) => u.id === a.owner)?.name;
  const total =
    accounts.reduce((sum, a) => sum + Math.round(a.balance * 100), 0) / 100;
  const metrics = (values: Row) => (
    <div className="metrics">
      {Object.entries(values).map(([label, value]) => (
        <section key={label}>
          <small>{label}</small>
          <strong>{value}</strong>
        </section>
      ))}
    </div>
  );
  const cards = (
    <section>
      <h3>{admin ? "Account controls" : "My accounts"}</h3>
      {accounts.map((a) => (
        <div className="row" key={a.number}>
          <span className="symbol">
            <Landmark />
          </span>
          <div className="grow">
            <b>
              {admin ? owner(a) + " · " : ""}
              {title(a.kind)}
            </b>
            <small>{a.number}</small>
          </div>
          <div className="text-right">
            <b>{money(a.balance)}</b>
            <small>{a.state}</small>
          </div>
          {admin &&
            (a.state === "PENDING"
              ? ["ACTIVE", "REJECTED"]
              : a.state === "ACTIVE"
                ? ["FROZEN"]
                : a.state === "FROZEN"
                  ? ["ACTIVE"]
                  : []
            ).map((next) => (
              <button
                className="light"
                key={next}
                onClick={() =>
                  act(
                    () => api.put("/admin/accounts/" + a.number + "/" + next),
                    "Account updated",
                    "Set " + a.number + " to " + next + "?",
                  )
                }
              >
                {next === "ACTIVE"
                  ? a.state === "PENDING"
                    ? "Approve"
                    : "Unfreeze"
                  : next === "FROZEN"
                    ? "Freeze"
                    : "Reject"}
              </button>
            ))}
        </div>
      ))}
      {!accounts.length && <p>No accounts yet.</p>}
      {!admin && (
        <button
          className="light mt-4"
          onClick={() => go("Accounts")}
          style={{ display: page === "Accounts" ? "none" : undefined }}
        >
          <Plus />
          Open account
        </button>
      )}
    </section>
  );
  const history = (
    <section>
      <h3>
        {page === "Overview" ? "Recent activity" : "Transactions"}
        {page === "Overview" && (
          <button className="link" onClick={() => go("History")}>
            View all <ChevronRight />
          </button>
        )}
      </h3>
      {page === "History" && (
        <div className="tools">
          {(["kind", "status", "number"] as const).map((k) => (
            <select
              aria-label={k}
              key={k}
              value={filters[k]}
              onChange={(e) =>
                filter({ ...filters, page: 0, [k]: e.target.value })
              }
            >
              <option value="">Any {k}</option>
              {(k === "kind"
                ? ["TRANSFER", "DEPOSIT", "WITHDRAW", "REVERSAL"]
                : k === "status"
                  ? ["SUCCESS", "FAILED", "REVERSED", "PENDING"]
                  : accounts.map((a) => a.number)
              ).map((s) => (
                <option key={s}>{s}</option>
              ))}
            </select>
          ))}
          <button
            className="light"
            onClick={() =>
              filter({ ...filters, oldest: !filters.oldest, page: 0 })
            }
          >
            {filters.oldest ? "Oldest" : "Newest"} first
          </button>
          {!admin && (
            <button
              onClick={() =>
                act(async () => {
                  const r = await api.get("/statement", {
                    params: { number: filters.number },
                    responseType: "blob",
                  });
                  const a = document.createElement("a");
                  a.href = URL.createObjectURL(r.data);
                  a.download = "statement.csv";
                  a.click();
                  setTimeout(() => URL.revokeObjectURL(a.href), 2000);
                }, "Statement downloaded")
              }
            >
              <Download /> CSV
            </button>
          )}
        </div>
      )}
      {tx.slice(0, page === "Overview" ? 5 : 20).map((t) => {
        const incoming = own(t.target) && !own(t.source);
        return (
          <button
            className="row transaction"
            key={t.ref}
            onClick={() => show(t)}
          >
            <span className={"symbol " + (incoming ? "" : "out")}>
              {incoming ? <ArrowDownLeft /> : <ArrowUpRight />}
            </span>
            <div className="grow">
              <b>{title(t.kind)}</b>
              <small>
                {date(t.created)} · {t.source} → {t.target || "Unknown"}
              </small>
            </div>
            <div className="text-right">
              <b>{money(t.amount)}</b>
              <small
                className={
                  t.status === "FAILED" ? "text-rose-600" : "text-teal-700"
                }
              >
                {t.status}
              </small>
            </div>
            <ChevronRight />
          </button>
        );
      })}
      {!tx.length && <p>No matching activity.</p>}
      {page === "History" && (
        <div className="tools mt-4">
          <button
            disabled={!filters.page}
            onClick={() => filter({ ...filters, page: filters.page - 1 })}
          >
            Previous
          </button>
          Page {filters.page + 1}
          <button
            disabled={tx.length < 20}
            onClick={() => filter({ ...filters, page: filters.page + 1 })}
          >
            Next
          </button>
        </div>
      )}
    </section>
  );
  const spending = ["TRANSFER", "WITHDRAW"].map((kind) => ({
    name: title(kind),
    value: tx
      .filter(
        (t) =>
          t.kind === kind &&
          t.status === "SUCCESS" &&
          own(t.source) &&
          !own(t.target),
      )
      .reduce((sum, t) => sum + Number(t.amount), 0),
  }));
  const analytics = (
    <section>
      <h3>Spending</h3>
      <small>External outflows · latest 20 transactions</small>
      {spending.some((s) => s.value) ? (
        <ResponsiveContainer width="100%" height={190}>
          <PieChart>
            <Pie
              data={spending}
              dataKey="value"
              innerRadius={57}
              outerRadius={82}
              paddingAngle={4}
              stroke="none"
            >
              {["#0ca99a", "#183860"].map((c) => (
                <Cell key={c} fill={c} />
              ))}
            </Pie>
            <Tooltip formatter={(v) => money(Number(v))} />
          </PieChart>
        </ResponsiveContainer>
      ) : (
        <p>No external spending yet.</p>
      )}
      {spending.map((s, i) => (
        <div className="row" key={s.name}>
          <span className={"dot " + (i ? "bg-slate-800" : "bg-teal-500")} />
          {s.name}
          <b className="ml-auto">{money(s.value)}</b>
        </div>
      ))}
    </section>
  );

  function send(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const body = {
      ...Object.fromEntries(new FormData(form)),
      kind: page === "Transfer" ? "TRANSFER" : cash,
    };
    const signature = JSON.stringify(body);
    act(
      async () => {
        if (key.current.body !== signature)
          key.current = { body: signature, id: crypto.randomUUID() };
        const r = await api.post("/transactions", body, {
          headers: { "Idempotency-Key": key.current.id },
        });
        key.current.body = "";
        form.reset();
        go("Overview");
        return r;
      },
      "Payment complete",
      "Confirm " +
        body.kind.toLowerCase() +
        " of " +
        money(String(new FormData(form).get("amount"))) +
        "?",
    );
  }
  return (
    <div className="desk">
      <aside>
        {brand}
        <nav>
          {pages.map((p) => {
            const Icon = views[p];
            return (
              <button
                key={p}
                className={p === page ? "selected" : ""}
                onClick={() => go(p)}
              >
                <Icon />
                {p}
              </button>
            );
          })}
        </nav>
        <button onClick={logout}>
          <LogOut />
          Sign out
        </button>
      </aside>
      <main className="content">
        <header>
          <div>
            <small>{admin ? "ADMINISTRATION" : "PERSONAL BANKING"} / INR</small>
            <h2>
              {page === "Overview" ? "Hello, " + user.name.split(" ")[0] : page}
            </h2>
          </div>
          <span className="tag">Virtual funds only</span>
        </header>
        {(busy || loading) && (
          <div className="animate-pulse text-teal-700 mb-3">Working…</div>
        )}
        <fieldset disabled={busy}>
          {page === "Overview" &&
            (admin ? (
              <>
                {metrics(data.stats || {})}
                {cards}
                {history}
              </>
            ) : (
              <>
                <div className="hero">
                  <small>Combined balance</small>
                  <h1>{money(total)}</h1>
                  <div className="tools">
                    <button onClick={() => go("Transfer")}>
                      <ArrowUpRight />
                      Transfer
                    </button>
                    <button className="light" onClick={() => go("Cash")}>
                      <ArrowLeftRight />
                      Deposit / withdraw
                    </button>
                  </div>
                </div>
                <div className="columns">
                  <div>{history}</div>
                  <div>
                    {cards}
                    {analytics}
                  </div>
                </div>
              </>
            ))}
          {page === "Accounts" && (
            <>
              {cards}
              {!admin && (
                <section>
                  <h3>Request an account</h3>
                  <p>An administrator approves new accounts before use.</p>
                  <div className="tools">
                    {["SAVINGS", "CURRENT"].map((kind) => (
                      <button
                        key={kind}
                        onClick={() =>
                          act(
                            () => api.post("/accounts", { kind }),
                            "Request submitted",
                            "Open a " + kind.toLowerCase() + " account?",
                          )
                        }
                      >
                        <Plus />
                        {title(kind)}
                      </button>
                    ))}
                  </div>
                </section>
              )}
            </>
          )}
          {page === "History" && history}
          {(page === "Transfer" || page === "Cash") && (
            <section className="max-w-xl">
              <h3>
                {page === "Cash"
                  ? "Deposit or withdraw"
                  : "Send to a BankSync account"}
              </h3>
              {!active.length ? (
                <p>
                  You need an active account. Open Accounts to check approval.
                </p>
              ) : (
                <form key={page} onSubmit={send}>
                  {page === "Cash" && (
                    <label>
                      Operation
                      <select
                        value={cash}
                        onChange={(e) => select(e.target.value)}
                      >
                        <option>DEPOSIT</option>
                        <option>WITHDRAW</option>
                      </select>
                    </label>
                  )}
                  <label>
                    Account
                    <select name="account">
                      {active.map((a) => (
                        <option key={a.number} value={a.number}>
                          {a.number} · {money(a.balance)}
                        </option>
                      ))}
                    </select>
                  </label>
                  {page === "Transfer" && (
                    <label>
                      Recipient account
                      <input
                        required
                        pattern="[0-9]{12}"
                        name="target"
                        placeholder="12 digits"
                      />
                    </label>
                  )}
                  <label>
                    Amount in INR
                    <input
                      required
                      name="amount"
                      type="number"
                      step=".01"
                      min=".01"
                      placeholder="0.00"
                    />
                  </label>
                  <button>
                    Review transaction <ChevronRight />
                  </button>
                </form>
              )}
            </section>
          )}
          {page === "Alerts" && (
            <section>
              <h3>Rule-based alerts</h3>
              {!data.alerts?.length && <p>No alerts.</p>}
              {data.alerts?.map((a: Row) => (
                <div className="row" key={a.ref}>
                  <div className="grow">
                    <b>
                      {a.risk} · {a.score} · {a.reasons}
                    </b>
                    <small>{a.ref}</small>
                  </div>
                  {a.reviewed ? (
                    "Reviewed"
                  ) : (
                    <button
                      onClick={() =>
                        act(() => api.put("/admin/alerts/" + a.ref), "Reviewed")
                      }
                    >
                      Mark reviewed
                    </button>
                  )}
                </div>
              ))}
            </section>
          )}
          {page === "Performance" && (
            <section>
              <h3>Concurrent transfers</h3>
              <p>
                Run simultaneous requests between two isolated test accounts.
              </p>
              <div className="tools">
                {[10, 50, 100, 500, 1000].map((n) => (
                  <button
                    key={n}
                    onClick={() =>
                      act(
                        () => api.post("/admin/benchmarks/" + n),
                        "Run complete",
                      )
                    }
                  >
                    {n}
                  </button>
                ))}
              </div>
              {runs.map((r) => (
                <div key={r.id} className="row">
                  <b>{r.requests} requests</b>
                  {r.succeeded} passed · {r.failed} failed · {r.tps.toFixed(1)}{" "}
                  successful/s · mean {r.mean_ms.toFixed(1)} ms · p95{" "}
                  {r.p95_ms.toFixed(1)} ms ·{" "}
                  {r.conserved ? "Balanced" : "Check balances"}
                </div>
              ))}
            </section>
          )}
        </fieldset>
        {detail && (
          <div className="overlay">
            <section className="max-w-lg w-full">
              <h3>Transaction details</h3>
              {Object.entries(detail).map(([k, v]) => (
                <div className="row justify-between" key={k}>
                  <small>{k}</small>
                  {String(v ?? "—")}
                </div>
              ))}
              <button className="mt-4" onClick={() => show(undefined)}>
                Close
              </button>
            </section>
          </div>
        )}
        {note && (
          <div role="status" className="toast">
            {note}
          </div>
        )}
      </main>
    </div>
  );
}
createRoot(document.getElementById("root")!).render(<App />);
