package com.cainanbt.softwares.controleja.services.salary;

import com.cainanbt.softwares.controleja.dtos.TransactionDTO;
import com.cainanbt.softwares.controleja.entities.Accounts;
import com.cainanbt.softwares.controleja.entities.Category;
import com.cainanbt.softwares.controleja.entities.SalaryEntry;
import com.cainanbt.softwares.controleja.entities.Transactions;
import com.cainanbt.softwares.controleja.entities.Users;
import com.cainanbt.softwares.controleja.enums.AccountType;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import com.cainanbt.softwares.controleja.exceptions.models.BadRequestException;
import com.cainanbt.softwares.controleja.repositories.CategoryRepository;
import com.cainanbt.softwares.controleja.repositories.SalaryEntryRepository;
import com.cainanbt.softwares.controleja.repositories.TransactionRepository;
import com.cainanbt.softwares.controleja.services.AccountsService;
import com.cainanbt.softwares.controleja.services.TransactionService;
import com.cainanbt.softwares.controleja.services.transactions.TransactionComposition;
import com.cainanbt.softwares.controleja.utils.ConstsMessages;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import com.cainanbt.softwares.controleja.utils.ID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Mantem as receitas previstas do salario na lista de transacoes. So mexe no que ainda esta pendente;
 * o que foi pago ou apagado pelo usuario fica como esta.
 */
@Component
@RequiredArgsConstructor
class SalaryLauncher {

    record Payment(String month, int part, LocalDate date, BigDecimal amount, String name) {
    }

    private final SalaryEntryRepository entries;
    private final TransactionRepository transactions;
    private final TransactionService transactionService;
    private final AccountsService accountsService;
    private final CategoryRepository categories;

    /**
     * Cria o que falta. Com [update], quando o salario muda, tambem ajusta os pendentes futuros e retira os
     * que deixaram de existir; sem ele, o que o usuario alterou na lista fica como esta.
     */
    void sync(Users user, UUID accountId, List<Payment> payments, boolean update) {
        Accounts account = accountId == null ? null : account(user, accountId);
        if (update && account != null) {
            requireNotSavings(account);
        }
        LocalDate today = LocalDate.now(DateUtils.zoneId);
        long todayStart = today.atStartOfDay(DateUtils.zoneId).toInstant().toEpochMilli();
        List<SalaryEntry> existing = entries.findByUserId(user.getId());

        for (SalaryEntry entry : update ? existing : List.<SalaryEntry>of()) {
            Optional<Transactions> found = pending(user, entry.getTransactionId())
                    .filter(transaction -> transaction.getDate() >= todayStart);
            if (found.isEmpty()) {
                continue;
            }
            Transactions transaction = found.get();
            Payment payment = payments.stream()
                    .filter(item -> item.month().equals(entry.getMonth()) && item.part() == entry.getPart()
                            && !item.date().isBefore(today))
                    .findFirst().orElse(null);
            if (account == null || payment == null) {
                transaction.setDeletedAt(DateUtils.getEpochNow());
                entries.delete(entry);
            } else {
                transaction.setName(payment.name());
                transaction.setAmount(payment.amount());
                transaction.setDate(epoch(payment.date()));
                transaction.setAccount(account);
            }
            transaction.setUpdatedAt(DateUtils.getEpochNow());
            transactions.save(transaction);
        }
        if (account == null) {
            return;
        }
        for (Payment payment : payments) {
            boolean launched = existing.stream()
                    .anyMatch(entry -> entry.getMonth().equals(payment.month()) && entry.getPart() == payment.part());
            if (launched || payment.date().isBefore(today)) {
                continue;
            }
            create(user, account, payment);
        }
    }

    boolean isPaid(Users user, String month, int part) {
        return transaction(user, month, part).map(item -> Boolean.TRUE.equals(item.getPaid())).orElse(false);
    }

    record Paid(String month, int part, BigDecimal expected, BigDecimal received) {
    }

    /** Receitas do salario ja pagas, por qualquer tela. */
    List<Paid> paid(Users user) {
        return entries.findByUserId(user.getId()).stream()
                .flatMap(entry -> transaction(user, entry.getMonth(), entry.getPart())
                        .filter(item -> Boolean.TRUE.equals(item.getPaid()))
                        .map(item -> new Paid(entry.getMonth(), entry.getPart(), TransactionComposition.base(item),
                                item.getAmount()))
                        .stream())
                .toList();
    }

    /** Marca a receita prevista como recebida com o valor informado, sem criar outra. */
    void confirm(Users user, String month, int part, BigDecimal received) {
        transaction(user, month, part).ifPresent(transaction -> {
            Accounts account = transaction.getAccount();
            boolean wasPaid = Boolean.TRUE.equals(transaction.getPaid());
            account.credit(wasPaid ? received.subtract(transaction.getAmount()) : received);
            accountsService.update(account);
            long now = DateUtils.getEpochNow();
            transaction.setAmount(received);
            transaction.setPaid(true);
            transaction.setDate(Math.min(transaction.getDate(), now));
            transaction.setUpdatedAt(now);
            transactions.save(transaction);
        });
    }

    private Optional<Transactions> transaction(Users user, String month, int part) {
        return entries.findByUserId(user.getId()).stream()
                .filter(entry -> entry.getMonth().equals(month) && entry.getPart() == part)
                .findFirst()
                .flatMap(entry -> transactions.findById(entry.getTransactionId()))
                .filter(item -> item.getDeletedAt() == null && item.getUser().getId().equals(user.getId()));
    }

    private Optional<Transactions> pending(Users user, UUID id) {
        return transactions.findById(id)
                .filter(item -> item.getDeletedAt() == null && !Boolean.TRUE.equals(item.getPaid())
                        && item.getUser().getId().equals(user.getId()));
    }

    private Accounts account(Users user, UUID accountId) {
        return accountsService.findById(accountId)
                .filter(item -> item.getDeletedAt() == null && item.getUser().getId().equals(user.getId())
                        && item.getType() != AccountType.CREDIT_CARD)
                .orElseThrow(() -> new BadRequestException("Erro", "Escolha a conta que recebe o salário."));
    }

    private static void requireNotSavings(Accounts account) {
        if (account.getType() == AccountType.SAVINGS) {
            throw new BadRequestException("Erro", ConstsMessages.SAVINGS_SALARY_BLOCKED);
        }
    }

    private void create(Users user, Accounts account, Payment payment) {
        requireNotSavings(account);
        TransactionDTO dto = new TransactionDTO();
        dto.setName(payment.name());
        dto.setType(TransactionType.RECEITA);
        dto.setAmount(payment.amount());
        dto.setDate(epoch(payment.date()));
        dto.setAccountId(account.getId());
        dto.setCategoryId(category(user).getId());
        dto.setPaid(false);
        dto.setIsFixed(false);
        Transactions created = transactionService.createTransaction(dto);

        SalaryEntry entry = new SalaryEntry();
        entry.setId(ID.generate());
        entry.setUserId(user.getId());
        entry.setMonth(payment.month());
        entry.setPart(payment.part());
        entry.setTransactionId(created.getId());
        entries.save(entry);
    }

    /** A categoria "Salario" pode ter sido renomeada ou apagada: usa outra de receita. */
    private Category category(Users user) {
        return categories.findAllByUserIdAndNameAndDeletedAtIsNull(user.getId(), "Salário").stream()
                .filter(item -> TransactionType.RECEITA.name().equals(item.getCategoryType()))
                .findFirst()
                .or(() -> categories.findAllByUserIdAndCategoryTypeAndIsDefaultTrueAndEnabledTrueAndDeletedAtIsNull(
                        user.getId(), TransactionType.RECEITA.name()).stream().findFirst())
                .orElseThrow(() -> new BadRequestException("Erro", "Crie uma categoria de receita chamada Salário."));
    }

    private static long epoch(LocalDate date) {
        return date.atTime(12, 0).atZone(DateUtils.zoneId).toInstant().toEpochMilli();
    }
}
