package dev.victorpimenta.gamestore.payment;

public class PaymentGatewayException extends RuntimeException {

  public PaymentGatewayException(String message, Throwable cause) {
    super(message, cause);
  }
}
