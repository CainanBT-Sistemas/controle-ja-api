package com.cainanbt.softwares.controleja.dtos.invoices;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.util.UUID;

@Data
public class InvoicePaymentRequestDTO {
    @NotNull(message = "A conta de pagamento é obrigatória")
    private UUID accountId;

    @NotNull(message = "O valor do pagamento é obrigatório")
    @DecimalMin(value = "0.01", message = "O valor do pagamento deve ser maior que zero")
    @Digits(integer = 36, fraction = 2, message = "Informe o valor do pagamento com até duas casas decimais")
    private BigDecimal amount;

    @DecimalMin(value = "0.00", message = "Os juros da fatura não podem ser negativos")
    @Digits(integer = 36, fraction = 2, message = "Informe os juros da fatura com até duas casas decimais")
    private BigDecimal interestAmount;

    @DecimalMin(value = "0.00", message = "A multa da fatura não pode ser negativa")
    @Digits(integer = 36, fraction = 2, message = "Informe a multa da fatura com até duas casas decimais")
    private BigDecimal fineAmount;

    @DecimalMin(value = "0.00", message = "Os acréscimos da fatura não podem ser negativos")
    @Digits(integer = 36, fraction = 2, message = "Informe os acréscimos com até duas casas decimais")
    private BigDecimal surchargeAmount;

    @DecimalMin(value = "0.00", message = "O desconto da fatura não pode ser negativo")
    @Digits(integer = 36, fraction = 2, message = "Informe o desconto com até duas casas decimais")
    private BigDecimal discountAmount;

    private Long paymentDate;
    private String notes;
    private Boolean advancePayment;
}
