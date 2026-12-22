package com.cainanbt.softwares.controleja.dtos;

import com.cainanbt.softwares.controleja.dtos.validation.OnCreate;
import com.cainanbt.softwares.controleja.enums.DrivingPredominance;
import com.cainanbt.softwares.controleja.enums.FuelType;
import com.cainanbt.softwares.controleja.enums.RecurrenceFrequency;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import com.cainanbt.softwares.controleja.utils.StrictBigDecimalDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Data
public class TransactionDTO {

    @NotBlank(message = "O nome é obrigatório")
    @Size(max = 120, message = "O nome deve ter no máximo 120 caracteres")
    private String name;

    @Size(max = 500, message = "A descrição deve ter no máximo 500 caracteres")
    private String description;

    @NotNull(message = "O tipo é obrigatório (RECEITA, DESPESA)")
    private TransactionType type;

    @NotNull(message = "O valor é obrigatório")
    @DecimalMin(value = "0.01", message = "O valor deve ser maior que zero")
    private BigDecimal amount;

    @DecimalMin("0.01") @Digits(integer = 36, fraction = 2)
    private BigDecimal originalAmount;
    @DecimalMin("0.00") @Digits(integer = 36, fraction = 2)
    private BigDecimal interestAmount;
    @DecimalMin("0.00") @Digits(integer = 36, fraction = 2)
    private BigDecimal fineAmount;
    @DecimalMin("0.00") @Digits(integer = 36, fraction = 2)
    private BigDecimal surchargeAmount;
    @DecimalMin("0.00") @Digits(integer = 36, fraction = 2)
    private BigDecimal discountAmount;
    @Size(max = 200)
    private List<@NotNull @Valid TransactionItemDTO> items;
    private Boolean trackItemReceipts;

    @NotNull(groups = OnCreate.class, message = "A data é obrigatória")
    private Long date;

    private UUID accountId;

    private UUID categoryId;

    @Min(value = 1, message = "O número mínimo de parcelas é 1")
    @Max(value = 420, message = "O número máximo de parcelas é {value}")
    private Integer installments;

    @NotNull(message = "Deve ser informado se a transação foi paga ou não")
    private Boolean paid;

    //TRANSFERENCIA
    private UUID targetAccountId;

    //CARTÃO DE CREDITO OU FINANCIAMENTOS/PARCELAMENTOS
    private UUID creditCardId;
    private UUID targetInvoiceId;
    @NotNull(message = "Deve ser informado se a transação é fixa ou não")
    private Boolean isFixed;
    private RecurrenceFrequency recurrenceFrequency;
    private Long recurrenceEndDate;

    //VEICULOS
    private UUID vehicleId;
    @DecimalMin(value = "0.00", message = "O odômetro não pode ser negativo")
    @JsonDeserialize(using = StrictBigDecimalDeserializer.class)
    private BigDecimal currentOdometer;
    @Positive(message = "Litros deve ser maior que zero")
    private Double liters;
    private Boolean fullTank;
    private Boolean odometerJumpConfirmed;
    private FuelType fuelType;
    @Positive(message = "A eficiência deve ser maior que zero")
    private Double efficiency;
    private DrivingPredominance drivingPredominance;

}
