package vn.edu.uet.cinema.api.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimitWebConfig {

	@Bean
	ApiRateLimiter apiRateLimiter(RateLimitProperties properties) {
		return new ApiRateLimiter(properties, System::nanoTime);
	}

	@Bean
	WebMvcConfigurer bookingRateLimit(ApiRateLimiter limiter) {
		return new WebMvcConfigurer() {
			@Override
			public void addInterceptors(InterceptorRegistry registry) {
				registry.addInterceptor(new HandlerInterceptor() {
					@Override
					public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
						if ("POST".equals(request.getMethod())
							&& request.getUserPrincipal() instanceof JwtAuthenticationToken jwt) {
							limiter.booking(request.getRemoteAddr(), jwt.getToken().getSubject());
						}
						return true;
					}
				}).addPathPatterns("/api/bookings");
			}
		};
	}
}
