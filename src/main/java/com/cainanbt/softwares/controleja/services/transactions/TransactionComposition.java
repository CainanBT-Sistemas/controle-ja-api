package com.cainanbt.softwares.controleja.services.transactions;

import com.cainanbt.softwares.controleja.dtos.TransactionDTO;
import com.cainanbt.softwares.controleja.dtos.TransactionItemDTO;
import com.cainanbt.softwares.controleja.entities.TransactionAmounts;
import com.cainanbt.softwares.controleja.entities.Transactions;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import com.cainanbt.softwares.controleja.exceptions.models.BadRequestException;
import com.cainanbt.softwares.controleja.utils.ConstsMessages;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

public final class TransactionComposition {
    private TransactionComposition() {}

    public static boolean hasAmounts(TransactionDTO dto) {
        return dto.getOriginalAmount() != null || dto.getInterestAmount() != null || dto.getFineAmount() != null
                || dto.getSurchargeAmount() != null || dto.getDiscountAmount() != null;
    }

    public static boolean supports(TransactionType type) {
        return type == TransactionType.RECEITA || type == TransactionType.DESPESA;
    }

    public static void validateType(TransactionType type, TransactionDTO dto) {
        if (!supports(type) && (hasAmounts(dto) || dto.getItems() != null)) {
            throw invalid("A composição de valores e itens está disponível para receitas e despesas.");
        }
    }

    public static TransactionAmounts resolveAmounts(TransactionDTO dto, TransactionAmounts current, BigDecimal previous) {
        if (current == null && !hasAmounts(dto)) {
            return null;
        }
        BigDecimal interest = component(dto.getInterestAmount(), current == null ? null : current.interestAmount());
        BigDecimal fine = component(dto.getFineAmount(), current == null ? null : current.fineAmount());
        BigDecimal surcharge = component(dto.getSurchargeAmount(), current == null ? null : current.surchargeAmount());
        BigDecimal discount = component(dto.getDiscountAmount(), current == null ? null : current.discountAmount());
        BigDecimal original = dto.getOriginalAmount();
        if (original == null) {
            if (!hasAmounts(dto) && dto.getAmount() != null) {
                // Clientes antigos ainda enviam diretamente o valor efetivo.
                original = dto.getAmount().subtract(interest).subtract(fine).subtract(surcharge).add(discount);
            } else {
                original = current == null ? (previous == null ? dto.getAmount() : previous) : current.originalAmount();
            }
        }
        TransactionAmounts amounts = new TransactionAmounts(original, interest, fine, surcharge, discount);
        if (original == null || original.signum() <= 0 || amounts.effectiveAmount().signum() <= 0) {
            throw invalid("O valor original e o valor final devem ser maiores que zero.");
        }
        if (amounts.effectiveAmount().precision() - amounts.effectiveAmount().scale() > 36) {
            throw invalid("O valor final excede o máximo permitido.");
        }
        return amounts;
    }

    private static BigDecimal component(BigDecimal value, BigDecimal fallback) {
        return value == null ? (fallback == null ? BigDecimal.ZERO : fallback) : value;
    }

    public static BigDecimal base(Transactions transaction) {
        return transaction.getAmounts() == null ? transaction.getAmount() : transaction.getAmounts().originalAmount();
    }

    public static void applyItems(Transactions owner, List<TransactionItemDTO> requested, BigDecimal base) {
        List<TransactionItemDTO> items = requested == null ? owner.getItems() : requested;
        if (items == null) {
            return;
        }
        if (items.stream().map(TransactionItemDTO::amount).reduce(BigDecimal.ZERO, BigDecimal::add).compareTo(base) > 0) {
            throw invalid("A soma dos itens não pode exceder o valor original.");
        }
        if (requested != null) {
            java.util.Set<java.util.UUID> ids = new java.util.HashSet<>();
            owner.setItems(requested.stream().map(item -> {
                java.util.UUID id = item.id();
                if (id == null && owner.getItems() != null) {
                    id = owner.getItems().stream().filter(old -> old.name().equals(item.name()) && !ids.contains(old.id()))
                            .map(TransactionItemDTO::id).filter(java.util.Objects::nonNull).findFirst().orElse(null);
                }
                if (id == null) id = java.util.UUID.randomUUID();
                if (!ids.add(id)) throw invalid("Os identificadores dos itens devem ser únicos.");
                // Sem o campo, mantém o combinado anterior; zero remove.
                Integer count = item.receiptInstallments();
                Long firstDue = item.receiptFirstDue();
                if (count == null && owner.getItems() != null) {
                    java.util.UUID itemId = id;
                    TransactionItemDTO old = owner.getItems().stream()
                            .filter(previous -> itemId.equals(previous.id())).findFirst().orElse(null);
                    if (old != null) {
                        count = old.receiptInstallments();
                        firstDue = old.receiptFirstDue();
                    }
                }
                if (count == null || count == 0) return new TransactionItemDTO(item.name().strip(), item.amount(), id);
                if (firstDue == null || firstDue < 0 || firstDue > 4102444800000L) {
                    throw invalid("Informe o primeiro vencimento do combinado.");
                }
                if (item.amount().compareTo(BigDecimal.valueOf(count, 2)) < 0) {
                    throw invalid("O valor é pequeno demais para tantas parcelas.");
                }
                return new TransactionItemDTO(item.name().strip(), item.amount(), id, count, firstDue);
            }).toList());
        }
    }

    public static TransactionAmounts split(TransactionAmounts amounts, int index, int count) {
        if (amounts == null || count == 1) {
            return amounts;
        }
        TransactionAmounts portion = new TransactionAmounts(
                portion(amounts.originalAmount(), index, count), portion(amounts.interestAmount(), index, count),
                portion(amounts.fineAmount(), index, count), portion(amounts.surchargeAmount(), index, count),
                portion(amounts.discountAmount(), index, count));
        if (portion.originalAmount().signum() <= 0 || portion.effectiveAmount().signum() <= 0) {
            throw invalid("A divisão do valor e dos ajustes precisa deixar todas as parcelas com valor positivo.");
        }
        return portion;
    }

    private static BigDecimal portion(BigDecimal amount, int index, int count) {
        BigDecimal parts = BigDecimal.valueOf(count);
        BigDecimal floor = amount.divide(parts, 2, RoundingMode.DOWN);
        return index == 0 ? amount.subtract(floor.multiply(parts.subtract(BigDecimal.ONE))) : floor;
    }

    private static BadRequestException invalid(String message) {
        return new BadRequestException(ConstsMessages.ERROR_TITLE, message);
    }
}
