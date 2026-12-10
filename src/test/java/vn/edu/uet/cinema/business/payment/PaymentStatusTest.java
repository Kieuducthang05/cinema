package vn.edu.uet.cinema.business.payment;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PaymentStatusTest {

	@Test
	void activeOrSucceededIncludesCreatedPendingUnknownAndSucceeded() {
		assertThat(PaymentStatus.CREATED.isActiveOrSucceeded()).isTrue();
		assertThat(PaymentStatus.PENDING.isActiveOrSucceeded()).isTrue();
		assertThat(PaymentStatus.UNKNOWN.isActiveOrSucceeded()).isTrue();
		assertThat(PaymentStatus.SUCCEEDED.isActiveOrSucceeded()).isTrue();

		assertThat(PaymentStatus.FAILED.isActiveOrSucceeded()).isFalse();
		assertThat(PaymentStatus.EXPIRED.isActiveOrSucceeded()).isFalse();
	}

	@Test
	void terminalIncludesSucceededFailedAndExpired() {
		assertThat(PaymentStatus.SUCCEEDED.isTerminal()).isTrue();
		assertThat(PaymentStatus.FAILED.isTerminal()).isTrue();
		assertThat(PaymentStatus.EXPIRED.isTerminal()).isTrue();

		assertThat(PaymentStatus.CREATED.isTerminal()).isFalse();
		assertThat(PaymentStatus.PENDING.isTerminal()).isFalse();
		assertThat(PaymentStatus.UNKNOWN.isTerminal()).isFalse();
	}
}
