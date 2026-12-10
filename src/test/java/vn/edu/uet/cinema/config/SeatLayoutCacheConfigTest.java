package vn.edu.uet.cinema.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.convert.ApplicationConversionService;
import vn.edu.uet.cinema.business.auditorium.AuditoriumRepository;
import vn.edu.uet.cinema.business.auditorium.SeatLayoutReader;

class SeatLayoutCacheConfigTest {

	private final ApplicationContextRunner context = new ApplicationContextRunner()
		.withInitializer(application -> application.getBeanFactory()
			.setConversionService(ApplicationConversionService.getSharedInstance()))
		.withUserConfiguration(SeatLayoutCacheConfig.class)
		.withBean(AuditoriumRepository.class, () -> mock(AuditoriumRepository.class))
		.withPropertyValues("app.seat-layout-cache.ttl=PT10M", "app.seat-layout-cache.maximum-size=256");

	@Test
	void acceptsConfigurablePositiveLimits() {
		context.withPropertyValues("app.seat-layout-cache.ttl=PT1S", "app.seat-layout-cache.maximum-size=2")
			.run(application -> assertThat(application).hasSingleBean(SeatLayoutReader.class));
	}

	@Test
	void rejectsZeroAndNegativeTtlOrCapacityAtStartup() {
		for (String invalid : new String[] { "ttl=PT0S", "ttl=PT-1S", "maximum-size=0", "maximum-size=-1" }) {
			context.withPropertyValues("app.seat-layout-cache." + invalid)
				.run(application -> assertThat(application).hasFailed()
					.getFailure().hasRootCauseInstanceOf(IllegalArgumentException.class));
		}
	}
}
