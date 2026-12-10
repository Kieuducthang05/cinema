package vn.edu.uet.cinema.business.security;
public class InvalidVerificationException extends RuntimeException {
    public InvalidVerificationException() { super("Verification token is invalid or expired"); }
}
