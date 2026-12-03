package com.edifika.payment.online.interfaces.rest.resources;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Intento de pago en linea. debtId = id de la cuota. declineMessage es el texto para el usuario. */
public record OnlinePaymentResource(Long id, Long debtId, Long userId, Long unitId, Long buildingId, BigDecimal amount,
                                    String currency, LocalDateTime paymentDate, String paymentMethod, String status,
                                    String declineReason, String declineMessage, Long paymentId, Long receiptId,
                                    String receiptNumber, String providerTransactionId, String cardLastFour, String cardBrand,
                                    DepositAccountResource depositAccount, boolean replayed) {}
