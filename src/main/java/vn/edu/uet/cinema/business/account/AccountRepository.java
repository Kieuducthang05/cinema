package vn.edu.uet.cinema.business.account;

import java.util.Optional;
import java.util.UUID;

public interface AccountRepository {

	Optional<Account> findById(UUID id);

	Optional<Account> findByEmail(String email);

	boolean existsByEmail(String email);

	/** Saves the new customer and their verification delivery in one transaction. */
	Account registerCustomer(Account account);

	/** @throws EmailTakenException if the email is already taken */
	Account save(Account account);
}
