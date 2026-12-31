package com.cainanbt.softwares.controleja.services;

import com.cainanbt.softwares.controleja.dtos.TripDTO;
import com.cainanbt.softwares.controleja.dtos.dashboard.DashboardAlertDTO;
import com.cainanbt.softwares.controleja.entities.Accounts;
import com.cainanbt.softwares.controleja.enums.AccountType;
import com.cainanbt.softwares.controleja.repositories.AccountsRepository;
import com.cainanbt.softwares.controleja.services.InvoicesService;
import com.cainanbt.softwares.controleja.services.transactions.ItemReceiptService;
import com.cainanbt.softwares.controleja.entities.InstallmentPlan;
import com.cainanbt.softwares.controleja.repositories.InstallmentPlanRepository;
import com.cainanbt.softwares.controleja.entities.Transactions;
import com.cainanbt.softwares.controleja.entities.Trip;
import com.cainanbt.softwares.controleja.entities.Users;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import com.cainanbt.softwares.controleja.exceptions.models.BadRequestException;
import com.cainanbt.softwares.controleja.exceptions.models.ForbiddenException;
import com.cainanbt.softwares.controleja.repositories.TransactionRepository;
import com.cainanbt.softwares.controleja.repositories.TripRepository;
import com.cainanbt.softwares.controleja.utils.ConstsMessages;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import com.cainanbt.softwares.controleja.utils.SecurityContextUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional
public class TripService {
    private final TripRepository trips;
    private final TransactionRepository transactions;
    private final EntitlementService entitlements;
    private final InstallmentPlanRepository installments;
    private final InvoicesService invoices;
    private final AccountsRepository accountsRepository;
    private final AccountsService accounts;
    private final ItemReceiptService itemReceipts;
    private final com.cainanbt.softwares.controleja.services.entitlements.EntitlementMutationGuard mutationGuard;

    public List<TripDTO.Response> list() {
        UUID userId = requirePlus();
        return trips.findByUserIdOrderByCreatedAtDesc(userId).stream().map(this::describe).toList();
    }

    public TripDTO.Response create(TripDTO dto) {
        UUID userId = requirePlus();
        Trip trip = new Trip();
        trip.setId(UUID.randomUUID());
        trip.setUserId(userId);
        trip.setCreatedAt(DateUtils.getEpochNow());
        return save(trip, dto);
    }

    public TripDTO.Response update(UUID id, TripDTO dto) {
        // Mesmo bloqueio do recebimento: um salvar simultâneo apagaria o pagamento.
        invoices.lockPaymentsForUser(requirePlus());
        return save(find(id), dto);
    }

    public void delete(UUID id) {
        trips.delete(find(id));
    }

    /** Registra o que a pessoa devolveu: entra na conta como reembolso. */
    public TripDTO.Response receive(UUID id, UUID participantId, TripDTO.Receipt dto) {
        UUID userId = requirePlus();
        invoices.lockPaymentsForUser(userId);
        Trip trip = find(id);
        TripDTO.Response current = describe(trip);
        TripDTO.Participant person = trip.getParticipants().stream()
                .filter(p -> !p.me() && participantId.equals(p.id())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (receiptIds(person).contains(dto.requestId())) {
            return current;
        }
        if (transactions.existsById(dto.requestId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Este identificador já foi utilizado em outra operação.");
        }
        BigDecimal outstanding = current.participants().stream()
                .filter(share -> participantId.equals(share.id())).findFirst().orElseThrow().outstanding();
        BigDecimal amount = dto.amount().setScale(2, RoundingMode.UNNECESSARY);
        if (amount.compareTo(outstanding) > 0) {
            throw bad("O valor é maior do que falta receber desta pessoa.");
        }
        Users user = SecurityContextUtils.getCurrentUser();
        Accounts account = accountsRepository.findById(dto.accountId())
                .filter(a -> a.getUser().getId().equals(userId) && Boolean.TRUE.equals(a.getEnabled())
                        && a.getType() != AccountType.CREDIT_CARD)
                .orElseThrow(() -> bad("Escolha uma conta ativa sua para receber o valor."));
        if (account.getType() == AccountType.SAVINGS) {
            throw bad(ConstsMessages.SAVINGS_ONLY_TRANSFER);
        }
        mutationGuard.reconcileForMutation(user);
        mutationGuard.requireAvailable(account);
        String name = "Recebimento · " + person.name() + " · " + trip.getName();
        transactions.save(Transactions.builder().id(dto.requestId()).user(user)
                .name(name.substring(0, Math.min(name.length(), 100))).description("")
                .type(TransactionType.RECEITA).amount(amount).date(dto.date()).paid(true).fixed(false).enabled(true)
                .account(account).category(itemReceipts.reimbursementCategory(user))
                .createdAt(DateUtils.getEpochNow()).build());
        account.credit(amount);
        accounts.update(account);
        trip.setParticipants(trip.getParticipants().stream().map(p -> {
            if (!participantId.equals(p.id())) {
                return p;
            }
            List<UUID> ids = new ArrayList<>(receiptIds(p));
            ids.add(dto.requestId());
            return new TripDTO.Participant(p.name(), p.shares(), p.me(), p.paid(), p.id(), p.dueDate(), ids);
        }).toList());
        trips.save(trip);
        return describe(trip);
    }

    /** Partes a receber para a tela inicial. Fora do Plus não aparece nada, sem erro. */
    public List<DashboardAlertDTO> receivableAlerts(Users user, long end) {
        if (!entitlements.resolvePlan(user).isPlusEquivalent()) {
            return List.of();
        }
        List<DashboardAlertDTO> alerts = new ArrayList<>();
        for (Trip trip : trips.findByUserIdOrderByCreatedAtDesc(user.getId())) {
            for (TripDTO.Share share : describe(trip).participants()) {
                // Recebimento marcado como não pago no extrato já aparece como receita pendente.
                BigDecimal open = share.me() ? BigDecimal.ZERO
                        : share.outstanding().subtract(unpaid(trip, share.id()));
                if (open.signum() <= 0
                        || (share.dueDate() != null && share.dueDate() > end)) {
                    continue;
                }
                alerts.add(DashboardAlertDTO.builder().id(trip.getId()).referenceId(share.id())
                        .description(share.name() + " · " + trip.getName())
                        .amount(open).dueDate(share.dueDate()).type("DIVISAO").build());
            }
        }
        return alerts;
    }

    /** Despesas do período que podem entrar numa viagem. */
    public List<TripDTO.Expense> candidates(long start, long end) {
        UUID userId = requirePlus();
        return transactions.findTransactionsByMonth(userId, start, end).stream()
                .filter(tx -> isExpense(tx, userId))
                .map(this::purchase).distinct()
                .map(this::expense).toList();
    }

    /** Divide o total por cotas; os centavos que sobram ficam com o próprio usuário. */
    static List<TripDTO.Share> split(BigDecimal total, List<TripDTO.Participant> participants) {
        int shares = participants.stream().mapToInt(TripDTO.Participant::shares).sum();
        // Arredonda por pessoa, não por parte: assim a sobra não se acumula.
        List<BigDecimal> amounts = participants.stream()
                .map(p -> total.multiply(BigDecimal.valueOf(p.shares()))
                        .divide(BigDecimal.valueOf(shares), 2, RoundingMode.DOWN))
                .toList();
        BigDecimal remainder = total.subtract(amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        return java.util.stream.IntStream.range(0, participants.size()).mapToObj(i -> {
            TripDTO.Participant p = participants.get(i);
            BigDecimal amount = amounts.get(i);
            BigDecimal owed = p.me() ? amount.add(remainder) : amount;
            return new TripDTO.Share(p.name(), p.shares(), p.me(), p.paid(), owed, p.id(), p.dueDate(),
                    BigDecimal.ZERO, p.me() || p.paid() ? BigDecimal.ZERO : owed);
        }).toList();
    }

    private BigDecimal unpaid(Trip trip, UUID participantId) {
        return trip.getParticipants().stream().filter(p -> participantId.equals(p.id()))
                .filter(p -> !receiptIds(p).isEmpty())
                .flatMap(p -> transactions.findAllById(receiptIds(p)).stream())
                .filter(tx -> tx.getDeletedAt() == null && !Boolean.TRUE.equals(tx.getPaid()))
                .map(Transactions::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static List<UUID> receiptIds(TripDTO.Participant person) {
        return person.receiptIds() == null ? List.of() : person.receiptIds();
    }

    /** O recebido vem dos lançamentos vivos: apagar no extrato reabre a cobrança. */
    private BigDecimal received(TripDTO.Participant person, UUID userId) {
        if (receiptIds(person).isEmpty()) {
            return BigDecimal.ZERO;
        }
        return transactions.findAllById(receiptIds(person)).stream()
                .filter(tx -> tx.getUser().getId().equals(userId) && tx.getDeletedAt() == null
                        && tx.getType() == TransactionType.RECEITA && Boolean.TRUE.equals(tx.getPaid()))
                .map(Transactions::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private TripDTO.Response save(Trip trip, TripDTO dto) {
        if (dto.participants().stream().filter(TripDTO.Participant::me).count() != 1) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "A divisão precisa ter você entre os participantes.");
        }
        List<UUID> requested = dto.expenseIds().stream().distinct().toList();
        List<Transactions> found = transactions.findAllById(requested).stream()
                .filter(tx -> isExpense(tx, trip.getUserId())).toList();
        List<UUID> ids = found.stream().map(tx -> purchase(tx).getId()).distinct().toList();
        if (found.size() != requested.size()) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Há um gasto que não pode entrar na divisão. Atualize a lista.");
        }
        Map<UUID, TripDTO.Participant> before = new HashMap<>();
        if (trip.getParticipants() != null) {
            trip.getParticipants().forEach(p -> before.put(p.id(), p));
        }
        // O que já foi recebido fica com o servidor; o cliente só devolve o id de cada pessoa.
        List<TripDTO.Participant> people = dto.participants().stream().map(p -> {
            TripDTO.Participant old = p.id() == null ? null : before.get(p.id());
            return new TripDTO.Participant(p.name().strip(), p.shares(), p.me(),
                    old == null ? p.paid() : old.paid(), old == null ? UUID.randomUUID() : old.id(),
                    p.me() ? null : p.dueDate(), old == null ? List.of() : receiptIds(old));
        }).toList();
        boolean locked = before.values().stream().anyMatch(p -> received(p, trip.getUserId()).signum() > 0);
        // Gasto excluído depois já não vem do app e não conta como mudança.
        if (locked && (!new HashSet<>(ids).equals(transactions.findAllById(trip.getExpenseIds()).stream()
                .filter(tx -> isExpense(tx, trip.getUserId())).map(Transactions::getId)
                .collect(java.util.stream.Collectors.toSet()))
                || !sharesById(before.values()).equals(sharesById(people)))) {
            throw bad("Já há pagamento registrado. Para mudar gastos ou partes, apague o recebimento no extrato.");
        }
        Map<UUID, TripDTO.Adjustment> adjustments = adjustments(trip, dto, found);
        if (locked && found.stream().map(this::purchase).distinct().map(this::expense)
                .anyMatch(e -> adjusted(e, trip.getAdjustments()).amount()
                        .compareTo(adjusted(e, adjustments).amount()) != 0)) {
            throw bad("Já há pagamento registrado. Para mudar o valor de um gasto, apague o recebimento no extrato.");
        }
        trip.setAdjustments(adjustments);
        trip.setName(dto.name().strip());
        trip.setParticipants(people);
        trip.setExpenseIds(ids);
        trips.save(trip);
        return describe(trip);
    }

    private Map<UUID, TripDTO.Adjustment> adjustments(Trip trip, TripDTO dto, List<Transactions> found) {
        Map<UUID, TripDTO.Adjustment> saved = trip.getAdjustments() == null ? Map.of() : trip.getAdjustments();
        Map<UUID, TripDTO.Adjustment> result = new HashMap<>();
        found.stream().map(this::purchase).distinct().forEach(tx -> {
            TripDTO.Adjustment adjustment = (dto.adjustments() == null ? saved : dto.adjustments()).get(tx.getId());
            if (adjustment == null) {
                return;
            }
            int compared = adjustment.amount().compareTo(expense(tx).amount());
            // Só valida o que o app mandou: um gasto reduzido depois não impede salvar o resto.
            if (compared > 0 && dto.adjustments() != null && !adjustment.equals(saved.get(tx.getId()))) {
                throw bad("O valor que entra na divisão não pode passar do valor do gasto.");
            }
            if (compared != 0) {
                result.put(tx.getId(), new TripDTO.Adjustment(adjustment.amount(), adjustment.reason() == null || adjustment.reason().isBlank() ? null : adjustment.reason().strip()));
            }
        });
        return result;
    }

    /** Aplica o valor informado; se o gasto ficou menor que ele, vale o gasto inteiro. */
    private static TripDTO.Expense adjusted(TripDTO.Expense expense, Map<UUID, TripDTO.Adjustment> adjustments) {
        TripDTO.Adjustment adjustment = adjustments == null ? null : adjustments.get(expense.id());
        if (adjustment == null || adjustment.amount().compareTo(expense.fullAmount()) >= 0) {
            return expense;
        }
        return new TripDTO.Expense(expense.id(), expense.name(), expense.date(),
                adjustment.amount().setScale(2, RoundingMode.HALF_UP), expense.fullAmount(), adjustment.reason());
    }

    private TripDTO.Response describe(Trip trip) {
        // Gasto excluído depois deixa de contar.
        List<TripDTO.Expense> expenses = transactions.findAllById(trip.getExpenseIds()).stream()
                .filter(tx -> isExpense(tx, trip.getUserId()))
                .map(this::expense)
                .map(expense -> adjusted(expense, trip.getAdjustments()))
                .sorted(Comparator.comparing(TripDTO.Expense::date))
                .toList();
        BigDecimal total = expenses.stream().map(TripDTO.Expense::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        // Divisões antigas não tinham id por pessoa.
        if (trip.getParticipants().stream().anyMatch(p -> p.id() == null)) {
            trip.setParticipants(trip.getParticipants().stream().map(p -> p.id() != null ? p
                    : new TripDTO.Participant(p.name(), p.shares(), p.me(), p.paid(), UUID.randomUUID(),
                            p.dueDate(), receiptIds(p))).toList());
            trips.save(trip);
        }
        Map<UUID, TripDTO.Participant> people = new HashMap<>();
        trip.getParticipants().forEach(p -> people.put(p.id(), p));
        List<TripDTO.Share> shares = split(total, trip.getParticipants()).stream().map(share -> {
            if (share.me()) {
                return share;
            }
            BigDecimal got = received(people.get(share.id()), trip.getUserId());
            BigDecimal open = share.paid() ? BigDecimal.ZERO : share.amount().subtract(got).max(BigDecimal.ZERO);
            return new TripDTO.Share(share.name(), share.shares(), false,
                    share.paid() || (got.signum() > 0 && open.signum() == 0), share.amount(),
                    share.id(), share.dueDate(), got, open);
        }).toList();
        return new TripDTO.Response(trip.getId(), trip.getName(), shares, expenses, total);
    }

    private static Map<UUID, Integer> sharesById(Collection<TripDTO.Participant> people) {
        Map<UUID, Integer> shares = new HashMap<>();
        people.forEach(p -> shares.put(p.id(), p.shares()));
        return shares;
    }

    private static BadRequestException bad(String message) {
        return new BadRequestException(ConstsMessages.ERROR_TITLE, message);
    }

    private boolean isExpense(Transactions tx, UUID userId) {
        return (tx.getCategory() == null || !"Reajuste de Saldo".equals(tx.getCategory().getName()))
                && tx.getUser().getId().equals(userId) && tx.getType() == TransactionType.DESPESA
                && tx.getDeletedAt() == null && tx.getItemReceiptOwnerId() == null;
    }

    /** Parcelas em conta são uma transação cada; na viagem a compra entra inteira. */
    private Transactions purchase(Transactions tx) {
        return tx.getCreditCard() == null && !Boolean.TRUE.equals(tx.getFixed()) && tx.getParentTransaction() != null
                ? tx.getParentTransaction() : tx;
    }

    private TripDTO.Expense expense(Transactions tx) {
        BigDecimal amount = tx.getAmount();
        if (tx.getCreditCard() != null) {
            // Estornos entram como parcelas negativas da mesma compra.
            amount = installments.findByPurchaseId(tx.getId()).stream()
                    .filter(part -> part.getDeletedAt() == null && part.getAmount().signum() < 0)
                    .map(InstallmentPlan::getAmount)
                    .reduce(amount, BigDecimal::add);
        } else if (!Boolean.TRUE.equals(tx.getFixed())) {
            amount = transactions.findByParentTransactionId(tx.getId()).stream()
                    .filter(part -> isExpense(part, tx.getUser().getId()) && !Boolean.TRUE.equals(part.getFixed()))
                    .map(Transactions::getAmount)
                    .reduce(amount, BigDecimal::add);
        }
        BigDecimal full = amount.max(BigDecimal.ZERO);
        return new TripDTO.Expense(tx.getId(), tx.getName(), tx.getDate(), full, full, null);
    }

    private Trip find(UUID id) {
        UUID userId = requirePlus();
        return trips.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private UUID requirePlus() {
        Users user = SecurityContextUtils.getCurrentUser();
        if (!entitlements.resolvePlan(user).isPlusEquivalent()) {
            throw new ForbiddenException("Recurso do Plus", "Dividir gastos faz parte do plano Plus.");
        }
        return user.getId();
    }
}
