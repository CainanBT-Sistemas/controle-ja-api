package com.cainanbt.softwares.controleja.dtos.invoices;

import com.cainanbt.softwares.controleja.dtos.TransactionItemDTO;
import com.cainanbt.softwares.controleja.enums.RecurrenceFrequency;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Data
@Builder
public class InvoiceItemDTO {
    private UUID id;
    private UUID transactionId;
    private UUID purchaseId;
    private String description;
    private Long date;
    private Long transactionDate;
    private String name;
    private UUID categoryId;
    private String categoryName;
    private UUID accountId;
    private String accountName;
    private UUID creditCardId;
    private Integer currentInstallment;
    private Integer totalInstallmentsPlan;
    private BigDecimal purchaseTotalAmount;
    private Integer paidInstallments;
    private String type;
    private BigDecimal amount;
    private BigDecimal originalAmount;
    private BigDecimal interestAmount;
    private BigDecimal fineAmount;
    private BigDecimal surchargeAmount;
    private BigDecimal discountAmount;
    private BigDecimal itemsBaseAmount;
    private List<TransactionItemDTO> items;
    private UUID itemsOwnerId;
    private Boolean trackItemReceipts;
    private Boolean itemReceiptsClosed;
    private boolean itemReceiptMovement;
    private UUID itemReceiptOwnerId;
    private Boolean paid;
    private Boolean fixed;
    private Boolean isFixed;
    private UUID recurrenceRuleId;
    private RecurrenceFrequency recurrenceFrequency;
    private Boolean canEdit;
    private Boolean canCorrectAdvance;
    private UUID advanceOperationId;
    private String itemKind;
}
