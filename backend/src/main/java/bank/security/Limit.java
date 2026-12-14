package bank.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(-150)
public class Limit extends OncePerRequestFilter {
  private long minute;
  private final Map<String, Integer> counts = new HashMap<>();

  private synchronized boolean allowed(String ip, boolean auth) {
    long now = System.currentTimeMillis() / 60000;
    if (now != minute) {
      counts.clear();
      minute = now;
    }
    return counts.merge(ip + auth, 1, Integer::sum) <= (auth ? 25 : 300);
  }

  static void error(HttpServletResponse s, int status, String message) throws IOException {
    s.setStatus(status);
    s.setContentType("application/json");
    s.getWriter().write("{\"message\":\"" + message + "\"}");
  }

  protected void doFilterInternal(HttpServletRequest r, HttpServletResponse s, FilterChain chain)
      throws ServletException, IOException {
    if (!allowed(r.getRemoteAddr(), r.getRequestURI().startsWith("/api/auth/")))
      error(s, 429, "Try again next minute");
    else chain.doFilter(r, s);
  }
}
