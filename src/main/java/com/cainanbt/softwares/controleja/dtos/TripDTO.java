package com.cainanbt.softwares.controleja.dtos;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Viagem em que o usuário paga e os participantes devolvem a parte deles. */
public record TripDTO(
        @NotBlank @Size(max = 120) String name,
        @NotEmpty @Size(max = 50) List<@NotNull @Valid Participant> participants,
        @NotNull @Size(max = 500) List<@NotNull UUID> expenseIds,
        /* Por id do gasto. Nulo mantém o que está salvo (app antigo); vazio limpa. */
        @Size(max = 500) Map<@NotNull UUID, @NotNull @Valid Adjustment> adjustments
) {
    /** Só uma parte do gasto entra na divisão, com um motivo opcional para o grupo. */
    public record Adjustment(
            @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount,
            @Size(max = 80) String reason
    ) {
    }

    /** Cotas: um casal pode valer 2. {@code me} marca o próprio usuário. */
    public record Participant(
            @NotBlank @Size(max = 80) String name,
            @Min(1) @Max(20) int shares,
            boolean me,
            boolean paid,
            UUID id,
            Long dueDate,
            /* Lançamentos que quitam a parte; só o servidor preenche. */
            List<UUID> receiptIds
    ) {
        public Participant(String name, int shares, boolean me, boolean paid) {
            this(name, shares, me, paid, null, null, null);
        }
    }

    /** {@code requestId} vira o id do lançamento: repetir o pedido não duplica. */
    public record Receipt(
            @NotNull UUID requestId,
            @NotNull UUID accountId,
            @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount,
            @NotNull @Min(0) @Max(4102444800000L) Long date
    ) {
    }

    /** {@code amount} é o que entra na divisão; {@code fullAmount} é o gasto inteiro. */
    public record Expense(UUID id, String name, Long date, BigDecimal amount, BigDecimal fullAmount, String reason) {
    }

    public record Share(String name, int shares, boolean me, boolean paid, BigDecimal amount,
                        UUID id, Long dueDate, BigDecimal received, BigDecimal outstanding) {
    }

    public record Response(UUID id, String name, List<Share> participants, List<Expense> expenses, BigDecimal total) {
    }
}
