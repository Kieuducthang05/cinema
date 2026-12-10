package vn.edu.uet.cinema.api;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;
import vn.edu.uet.cinema.business.security.*;

/** Runs after JWT authentication; trusts only the socket address, never forwarded headers. */
public class SecurityRateFilter extends OncePerRequestFilter {
    private final RequestLimiter limiter;
    private final JsonMapper mapper=new JsonMapper();
    public SecurityRateFilter(RequestLimiter limiter) { this.limiter=limiter; }
    @Override
    protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
        throws ServletException,IOException {
        HttpServletRequest next=request;
        try {
            if("POST".equals(request.getMethod())) {
                String path=request.getServletPath();
                if(path.isEmpty()) path=request.getRequestURI().substring(request.getContextPath().length());
                if("/api/auth/login".equals(path)) {
                    byte[] body=request.getInputStream().readNBytes(8193);
                    String email=null;
                    if(body.length<=8192) {
                        try { var json=mapper.readTree(body); if(json!=null && json.path("email").isTextual()) email=json.path("email").asText(); }
                        catch(RuntimeException invalidJson) { /* IP still counts for malformed login. */ }
                    }
                    limiter.login(email,request.getRemoteAddr());
                    if(body.length>8192) { write(response,400,"Invalid request.",null);return; }
                    next=new ReplayRequest(request,body);
                } else {
                    var auth=SecurityContextHolder.getContext().getAuthentication();
                    if(auth!=null && auth.getPrincipal() instanceof Jwt jwt
                        && auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_CUSTOMER"))) {
                        UUID account=UUID.fromString(jwt.getSubject());
                        if("/api/bookings".equals(path)) limiter.booking(account,request.getRemoteAddr());
                        if("/api/me/email-verification/resend".equals(path)) limiter.resend(account);
                    }
                }
            }
        } catch(RateLimitException e) {
            response.setHeader("Retry-After",Long.toString(e.retryAfter()));
            write(response,429,e.getMessage(),e.code());return;
        } catch(DataAccessException | org.springframework.transaction.TransactionException unavailable) {
            write(response,503,"Security counter store is unavailable","SECURITY_STORE_UNAVAILABLE");return;
        }
        chain.doFilter(next,response);
    }
    private void write(HttpServletResponse response,int status,String detail,String code) throws IOException {
        response.setStatus(status);response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        var body=new java.util.LinkedHashMap<String,Object>();
        body.put("type","about:blank");body.put("title",org.springframework.http.HttpStatus.valueOf(status).getReasonPhrase());
        body.put("status",status);body.put("detail",detail);if(code!=null) body.put("code",code);
        response.getWriter().write(mapper.writeValueAsString(body));
    }
    private static class ReplayRequest extends HttpServletRequestWrapper {
        private final byte[] body;
        ReplayRequest(HttpServletRequest request,byte[] body) { super(request);this.body=body; }
        public ServletInputStream getInputStream() {
            var input=new ByteArrayInputStream(body);
            return new ServletInputStream() {
                public int read() { return input.read(); }
                public boolean isFinished() { return input.available()==0; }
                public boolean isReady() { return true; }
                public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException(); }
            };
        }
        public BufferedReader getReader() { return new BufferedReader(new InputStreamReader(getInputStream(),StandardCharsets.UTF_8)); }
    }
}
