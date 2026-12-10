package vn.edu.uet.cinema.business.security;
public class EmailNotVerifiedException extends RuntimeException {
    public EmailNotVerifiedException() { super("Verify your email before creating a hold"); }
}
