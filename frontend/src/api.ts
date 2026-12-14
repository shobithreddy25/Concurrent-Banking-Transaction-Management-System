import axios from "axios";
export const api = axios.create({ baseURL: "/api" });
type Tokens = { access: string; refresh: string };
let tokens: Tokens | undefined;
let rotating: Promise<void> | undefined;
export function session(t?: Tokens) {
  tokens = t;
}
api.interceptors.request.use((c) => {
  if (tokens && !c.url?.startsWith("/auth"))
    c.headers.Authorization = "Bearer " + tokens.access;
  return c;
});
api.interceptors.response.use(
  (r) => r,
  async (error) => {
    const c = error.config;
    if (
      tokens &&
      error.response?.status === 401 &&
      !c.retry &&
      !c.url.startsWith("/auth")
    ) {
      c.retry = true;
      if (c.headers.Authorization === "Bearer " + tokens.access) {
        const current = tokens;
        rotating ??= api
          .post("/auth/refresh", { refresh: current.refresh })
          .then((r) => {
            if (tokens === current) session(r.data);
          })
          .catch((e) => {
            session();
            location.reload();
            throw e;
          })
          .finally(() => {
            rotating = undefined;
          });
        await rotating;
      }
      return api(c);
    }
    throw error;
  },
);
export async function logout() {
  try {
    await api.post("/auth/logout", { refresh: tokens?.refresh });
  } finally {
    session();
    location.reload();
  }
}
