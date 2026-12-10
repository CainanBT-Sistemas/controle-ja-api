package com.cainanbt.softwares.controleja.entities;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

@Embeddable
@EqualsAndHashCode
public class TransactionAmounts {
    @Column(precision = 38, scale = 2)
    private BigDecimal originalAmount;
    @Column(precision = 38, scale = 2)
    private BigDecimal interestAmount;
    @Column(precision = 38, scale = 2)
    private BigDecimal fineAmount;
    @Column(precision = 38, scale = 2)
    private BigDecimal surchargeAmount;
    @Column(precision = 38, scale = 2)
    private BigDecimal discountAmount;

    protected TransactionAmounts() {}

    @JsonCreator
    public TransactionAmounts(
            @JsonProperty("originalAmount") BigDecimal originalAmount,
            @JsonProperty("interestAmount") BigDecimal interestAmount,
            @JsonProperty("fineAmount") BigDecimal fineAmount,
            @JsonProperty("surchargeAmount") BigDecimal surchargeAmount,
            @JsonProperty("discountAmount") BigDecimal discountAmount) {
        this.originalAmount = originalAmount;
        this.interestAmount = interestAmount;
        this.fineAmount = fineAmount;
        this.surchargeAmount = surchargeAmount;
        this.discountAmount = discountAmount;
    }

    @JsonProperty("originalAmount")
    public BigDecimal originalAmount() { return originalAmount; }

    @JsonProperty("interestAmount")
    public BigDecimal interestAmount() { return interestAmount; }

    @JsonProperty("fineAmount")
    public BigDecimal fineAmount() { return fineAmount; }

    @JsonProperty("surchargeAmount")
    public BigDecimal surchargeAmount() { return surchargeAmount; }

    @JsonProperty("discountAmount")
    public BigDecimal discountAmount() { return discountAmount; }

    public BigDecimal adjustments() {
        return zeroIfNull(interestAmount).add(zeroIfNull(fineAmount))
                .add(zeroIfNull(surchargeAmount)).subtract(zeroIfNull(discountAmount));
    }

    public BigDecimal effectiveAmount() {
        return originalAmount.add(adjustments());
    }

    public TransactionAmounts withOriginalAmount(BigDecimal amount) {
        return new TransactionAmounts(amount, interestAmount, fineAmount, surchargeAmount, discountAmount);
    }

    public boolean hasAdjustments() {
        return zeroIfNull(interestAmount).signum() != 0 || zeroIfNull(fineAmount).signum() != 0
                || zeroIfNull(surchargeAmount).signum() != 0 || zeroIfNull(discountAmount).signum() != 0;
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
