package vn.edu.uet.cinema.business.account;

import java.util.UUID;

public interface EmailVerification {
	void verify(String token);

	void resend(UUID accountId);
}
