package vn.edu.uet.cinema.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import vn.edu.uet.cinema.business.security.*;

class SecurityRateFilterTest {
    private final RequestLimiter limiter=mock(RequestLimiter.class);
    private final SecurityRateFilter filter=new SecurityRateFilter(limiter);
    private MockHttpServletRequest login(String body) {
        var request=new MockHttpServletRequest("POST","/api/auth/login");
        request.setContent(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        request.setRemoteAddr("192.0.2.1");request.addHeader("X-Forwarded-For","198.51.100.1");
        return request;
    }
    @Test
    void rejectionHappensBeforeAuthenticationAndDoesNotTrustForwardedHeaders() throws Exception {
        doThrow(new RateLimitException("RATE_LIMITED",300)).when(limiter).login("alice@example.com","192.0.2.1");
        var response=new MockHttpServletResponse();
        filter.doFilter(login("{\"email\":\"alice@example.com\",\"password\":\"private-password\"}"),response,
            (req,res)->{throw new AssertionError("BCrypt/controller must not be reached");});
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader("Retry-After")).isEqualTo("300");
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getContentAsString()).contains("RATE_LIMITED").doesNotContain("private-password");
    }
    @Test
    void malformedAndOversizedLoginStillCountAgainstIpWithoutEchoingBody() throws Exception {
        var response=new MockHttpServletResponse();
        filter.doFilter(login("x".repeat(8193)),response,(req,res)->{throw new AssertionError("Oversized input");});
        verify(limiter).login(null,"192.0.2.1");assertThat(response.getStatus()).isEqualTo(400);
        filter.doFilter(login("{broken"),new MockHttpServletResponse(),(req,res)->{});
        verify(limiter,times(2)).login(null,"192.0.2.1");
    }
    @Test
    void storeFailureFailsClosedWithSafeProblem() throws Exception {
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("private database details"))
            .when(limiter).login(any(),any());
        var response=new MockHttpServletResponse();
        filter.doFilter(login("{}"),response,(req,res)->{throw new AssertionError("Fail closed");});
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString()).contains("SECURITY_STORE_UNAVAILABLE").doesNotContain("private database details");
    }
}
