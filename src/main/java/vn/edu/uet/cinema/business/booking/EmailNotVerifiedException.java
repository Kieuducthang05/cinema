package vn.edu.uet.cinema.business.booking;

public class EmailNotVerifiedException extends RuntimeException {

	public EmailNotVerifiedException() {
		super("Verify your email before creating a Hold.");
	}
}
