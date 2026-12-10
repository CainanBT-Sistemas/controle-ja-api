package com.cainanbt.softwares.controleja.services.impl;

import com.cainanbt.softwares.controleja.dtos.TransactionDTO;
import com.cainanbt.softwares.controleja.dtos.invoices.AdvanceRequestDTO;
import com.cainanbt.softwares.controleja.dtos.invoices.AdvanceablePurchaseDTO;
import com.cainanbt.softwares.controleja.dtos.invoices.InvoiceDetailsDTO;
import com.cainanbt.softwares.controleja.dtos.invoices.InvoiceItemDTO;
import com.cainanbt.softwares.controleja.dtos.invoices.InvoicePaymentRequestDTO;
import com.cainanbt.softwares.controleja.dtos.invoices.RefundRequestDTO;
import com.cainanbt.softwares.controleja.entities.Accounts;
import com.cainanbt.softwares.controleja.entities.Category;
import com.cainanbt.softwares.controleja.entities.CreditCard;
import com.cainanbt.softwares.controleja.entities.InstallmentPlan;
import com.cainanbt.softwares.controleja.entities.Invoices;
import com.cainanbt.softwares.controleja.entities.TransactionAmounts;
import com.cainanbt.softwares.controleja.entities.Transactions;
import com.cainanbt.softwares.controleja.entities.Users;
import com.cainanbt.softwares.controleja.enums.OperationScope;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import com.cainanbt.softwares.controleja.exceptions.models.BadRequestException;
import com.cainanbt.softwares.controleja.exceptions.models.EntityNotFoundException;
import com.cainanbt.softwares.controleja.repositories.TransactionRepository;
import com.cainanbt.softwares.controleja.services.AccountsService;
import com.cainanbt.softwares.controleja.services.CategoryService;
import com.cainanbt.softwares.controleja.services.CreditCardService;
import com.cainanbt.softwares.controleja.services.InstallmentPlanService;
import com.cainanbt.softwares.controleja.services.InvoicesService;
import com.cainanbt.softwares.controleja.services.TransactionService;
import com.cainanbt.softwares.controleja.services.invoices.InvoiceDateService;
import com.cainanbt.softwares.controleja.services.invoices.InvoiceDomainValidator;
import com.cainanbt.softwares.controleja.services.invoices.InvoiceTotalsCalculator;
import com.cainanbt.softwares.controleja.services.invoices.InvoiceTotalsSummary;
import com.cainanbt.softwares.controleja.services.entitlements.EntitlementMutationGuard;
import com.cainanbt.softwares.controleja.services.web.InvoicesWebService;
import com.cainanbt.softwares.controleja.utils.ConstsMessages;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import com.cainanbt.softwares.controleja.utils.ID;
import com.cainanbt.softwares.controleja.utils.SecurityContextUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class InvoicesWebServiceImpl implements InvoicesWebService {

    private final InvoiceDateService invoiceDateService = new InvoiceDateService();
    private final InvoiceTotalsCalculator invoiceTotalsCalculator = new InvoiceTotalsCalculator();
    private final InvoiceDomainValidator invoiceDomainValidator = new InvoiceDomainValidator();

    private final InvoicesService invoicesService;
    private final InstallmentPlanService installmentPlanService;
    private final CreditCardService creditCardService;
    private final AccountsService accountsService;
    private final CategoryService categoryService;
    private final TransactionService transactionService;
    private final TransactionRepository transactionRepository;
    private final EntitlementMutationGuard entitlementGuard;

    /**
     * Monta a visão detalhada da fatura com datas, status, totais e itens enriquecidos pela transação pai.
     */
    @Override
    public Optional<InvoiceDetailsDTO> getInvoiceDetails(UUID cardId, Integer month, Integer year) {
        Users currentUser = SecurityContextUtils.getCurrentUser();

        Optional<Invoices> invOpt = invoicesService.findByCreditCardIdAndMonthAndYear(cardId, month, year);

        // If invoice not found, return a phantom DTO with calculated dates and computed status.
        if (invOpt.isEmpty()) {
            // Fetch card to build phantom values
            CreditCard card = creditCardService.findById(cardId).orElseThrow(() -> new BadRequestException("Erro", "Cartão não encontrado."));
            if (!card.getUser().getId().equals(currentUser.getId())) {
                throw new BadRequestException("Acesso Negado", "Cartão não pertence ao usuário autenticado.");
            }

            LocalDate closeLocal = invoiceDateService.calculateCloseDate(card, month, year);
            LocalDate expLocal = invoiceDateService.calculateExpirationDate(card, month, year);
            long closeEpoch = DateUtils.localDateToEpoch(closeLocal);
            long expEpoch = DateUtils.localDateToEpoch(expLocal);

            InvoiceDetailsDTO phantom = InvoiceDetailsDTO.builder()
                    .invoiceId(null)
                    .cardId(card.getId())
                    .cardName(card.getName())
                    .month(month)
                    .year(year)
                    .totalAmount(BigDecimal.ZERO)
                    .paidAmount(BigDecimal.ZERO)
                    .openAmount(BigDecimal.ZERO)
                    .interestAmount(BigDecimal.ZERO)
                    .fineAmount(BigDecimal.ZERO)
                    .surchargeAmount(BigDecimal.ZERO)
                    .discountAmount(BigDecimal.ZERO)
                    .expirationDate(expEpoch)
                    .closeDate(closeEpoch)
                    .status(invoiceDateService.calculateInvoiceStatus(card, false, BigDecimal.ZERO, closeLocal, expLocal, month, year))
                    .canPay(false)
                    .canAdvancePayment(false)
                    .canAdvanceInstallments(false)
                    .canRefund(false)
                    .canEditTransactions(false)
                    .canEditCard(true)
                    .items(List.of())
                    .build();

            return Optional.of(phantom);
        }

        Invoices inv = invOpt.get();

        if (!inv.getUser().getId().equals(currentUser.getId())) {
            throw new BadRequestException("Acesso Negado", "Fatura não pertence ao usuário autenticado.");
        }

        List<InstallmentPlan> invoiceItems = installmentPlanService.findByInvoiceIdAndUserId(inv.getId(), currentUser.getId());
        Map<UUID, Transactions> parentTransactions = findParentTransactions(invoiceItems);
        Map<UUID, PurchaseInstallmentProgress> purchaseProgressById = buildPurchaseInstallmentProgress(invoiceItems, currentUser.getId());
        List<InstallmentPlan> items = invoiceItems.stream()
                .filter(p -> p.getDeletedAt() == null)
                .filter(p -> !isInvoiceSummaryItem(p, parentTransactions))
                .sorted(invoiceItemNewestFirst(parentTransactions))
                .collect(Collectors.toList());

        InvoiceTotalsSummary totals = calculateInvoiceDetailsTotals(inv, items);

        LocalDate closeLocal = invoiceDateService.calculateCloseDate(inv.getCreditCard(), inv.getMonth(), inv.getYear());
        LocalDate expirationLocal = invoiceDateService.calculateExpirationDate(inv.getCreditCard(), inv.getMonth(), inv.getYear());
        Long closeDate = DateUtils.localDateToEpoch(closeLocal);
        Long expirationDate = DateUtils.localDateToEpoch(expirationLocal);
        String status = invoiceDateService.calculateInvoiceStatus(inv.getCreditCard(), inv.getPaid(), totals.openAmount(), closeLocal, expirationLocal, inv.getMonth(), inv.getYear());
        boolean closedOrPaid = invoiceDateService.isClosedOrPaid(status);

        List<InvoiceItemDTO> itemDTOs = items.stream()
                .map(i -> toInvoiceItemDTO(
                        i,
                        findParentTransaction(i, parentTransactions),
                        i.getPurchaseId() != null ? purchaseProgressById.get(i.getPurchaseId()) : null,
                        closedOrPaid
                ))
                .collect(Collectors.toList());

        InvoiceDetailsDTO dto = InvoiceDetailsDTO.builder()
                .invoiceId(inv.getId())
                .cardId(inv.getCreditCard() != null ? inv.getCreditCard().getId() : null)
                .cardName(inv.getCreditCard() != null ? inv.getCreditCard().getName() : null)
                .month(inv.getMonth())
                .year(inv.getYear())
                .totalAmount(totals.totalAmount())
                .paidAmount(totals.paidAmount())
                .openAmount(totals.openAmount())
                .interestAmount(totalChargesOfType(items, InvoiceTotalsCalculator.INTEREST_TYPE))
                .fineAmount(totalChargesOfType(items, InvoiceTotalsCalculator.FINE_TYPE))
                .surchargeAmount(totalChargesOfType(items, InvoiceTotalsCalculator.SURCHARGE_TYPE))
                .discountAmount(totalChargesOfType(items, InvoiceTotalsCalculator.DISCOUNT_TYPE).negate())
                .expirationDate(expirationDate)
                .closeDate(closeDate)
                .status(status)
                .canPay(totals.openAmount().compareTo(BigDecimal.ZERO) > 0)
                .canAdvancePayment(totals.openAmount().compareTo(BigDecimal.ZERO) > 0)
                .canAdvanceInstallments(!closedOrPaid)
                .canRefund(items.stream().anyMatch(this::isRefundableItem))
                .canEditTransactions(!closedOrPaid)
                .canEditCard(true)
                .items(itemDTOs)
                .build();

        return Optional.of(dto);
    }

    @Override
    public Optional<InvoiceDetailsDTO> getInvoiceDetailsById(UUID invoiceId) {
        Users currentUser = SecurityContextUtils.getCurrentUser();
        Invoices invoice = invoicesService.findByIdOrThrow(invoiceId);

        if (invoice.getDeletedAt() != null) {
            throw new EntityNotFoundException(ConstsMessages.ERROR_TITLE, "Fatura não encontrada.");
        }
        if (!invoice.getUser().getId().equals(currentUser.getId())) {
            throw new BadRequestException(ConstsMessages.ACCESS_DENIED_TITLE, "Fatura não pertence ao usuário autenticado.");
        }
        if (invoice.getCreditCard() == null) {
            throw new EntityNotFoundException(ConstsMessages.ERROR_TITLE, "Cartão da fatura não encontrado.");
        }

        return getInvoiceDetails(invoice.getCreditCard().getId(), invoice.getMonth(), invoice.getYear());
    }

    private Map<UUID, Transactions> findParentTransactions(List<InstallmentPlan> invoiceItems) {
        List<UUID> purchaseIds = invoiceItems.stream()
                .filter(item -> !InvoiceTotalsCalculator.isChargeItem(item) && !isPaymentItem(item))
                .map(InstallmentPlan::getPurchaseId)
                .filter(id -> id != null)
                .distinct()
                .collect(Collectors.toList());
        if (purchaseIds.isEmpty()) {
            return Map.of();
        }

        Map<UUID, Transactions> result = new HashMap<>();
        transactionRepository.findAllById(purchaseIds)
                .forEach(transaction -> result.put(transaction.getId(), transaction));
        return result;
    }

    /**
     * Ordena os itens pela data da transação vinculada ao purchaseId.
     */
    private Comparator<InstallmentPlan> invoiceItemNewestFirst(Map<UUID, Transactions> parentTransactions) {
        return Comparator
                .comparing(
                        (InstallmentPlan item) -> resolveInvoiceItemTransactionDate(item, parentTransactions),
                        Comparator.nullsLast(Comparator.reverseOrder())
                )
                .thenComparing(
                        InstallmentPlan::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())
                )
                .thenComparing(
                        InstallmentPlan::getDate,
                        Comparator.nullsLast(Comparator.reverseOrder())
                );
    }

    /**
     * Resolve a data efetiva da compra usando purchaseId para localizar a transação pai.
     */
    private Long resolveInvoiceItemTransactionDate(
            InstallmentPlan item,
            Map<UUID, Transactions> parentTransactions) {
        Transactions parent = findParentTransaction(item, parentTransactions);
        if (parent != null && parent.getDate() != null) {
            return parent.getDate();
        }
        if (item.getCreatedAt() != null) {
            return item.getCreatedAt();
        }
        return item.getDate();
    }

    private boolean isInvoiceSummaryItem(InstallmentPlan item, Map<UUID, Transactions> parentTransactions) {
        UUID purchaseId = item.getPurchaseId();
        if (purchaseId == null) {
            return false;
        }

        Transactions parent = parentTransactions.get(purchaseId);
        return parent != null && isPersistedInvoiceSummary(parent);
    }

    private boolean isPersistedInvoiceSummary(Transactions transaction) {
        String name = transaction.getName() != null ? transaction.getName().trim() : "";
        String categoryName = transaction.getCategory() != null ? transaction.getCategory().getName() : "";
        return transaction.getType() == TransactionType.DESPESA
                && name.startsWith("Fatura Cart")
                && "Fatura de Cartão".equalsIgnoreCase(categoryName);
    }

    private Transactions findParentTransaction(InstallmentPlan item, Map<UUID, Transactions> parentTransactions) {
        if (item.getPurchaseId() == null) {
            return null;
        }
        return parentTransactions.get(item.getPurchaseId());
    }

    private Map<UUID, PurchaseInstallmentProgress> buildPurchaseInstallmentProgress(List<InstallmentPlan> invoiceItems, UUID userId) {
        List<UUID> purchaseIds = invoiceItems.stream()
                .map(InstallmentPlan::getPurchaseId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (purchaseIds.isEmpty()) {
            return Map.of();
        }

        Map<UUID, PurchaseInstallmentProgress> progressById = new HashMap<>();
        for (UUID purchaseId : purchaseIds) {
            List<InstallmentPlan> activePurchaseItems = installmentPlanService.findActiveByPurchaseIdAndUserId(purchaseId, userId).stream()
                    .filter(item -> Boolean.TRUE.equals(item.getEnabled()))
                    .filter(item -> item.getAmount() != null && item.getAmount().compareTo(BigDecimal.ZERO) > 0)
                    .toList();
            BigDecimal totalAmount = activePurchaseItems.stream()
                    .map(InstallmentPlan::getAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            int paidInstallments = (int) activePurchaseItems.stream()
                    .filter(item -> Boolean.TRUE.equals(item.getPaid()))
                    .count();
            progressById.put(purchaseId, new PurchaseInstallmentProgress(totalAmount, paidInstallments));
        }
        return progressById;
    }

    private InvoiceItemDTO toInvoiceItemDTO(InstallmentPlan item, Transactions parentTransaction, PurchaseInstallmentProgress purchaseProgress, boolean closedOrPaid) {
        String itemKind = resolveItemKind(item);
        TransactionAmounts composition = "PURCHASE".equals(itemKind) ? item.getAmounts() : null;
        if (isPaymentItem(item) && parentTransaction != null) {
            composition = parentTransaction.getAmounts();
        }
        boolean showPurchaseItems = "PURCHASE".equals(itemKind) && parentTransaction != null;
        BigDecimal purchaseItemsBase = showPurchaseItems && parentTransaction.getItems() != null
                && !parentTransaction.getItems().isEmpty() ? resolvePurchaseItemsBase(parentTransaction) : null;
        boolean fixed = parentTransaction != null
                ? Boolean.TRUE.equals(parentTransaction.getFixed())
                : Boolean.TRUE.equals(item.getFixed());
        boolean pendingAdvance = isPendingAdvanceItem(item);
        return InvoiceItemDTO.builder()
                .id(item.getId())
                .transactionId(item.getPurchaseId())
                .purchaseId(item.getPurchaseId())
                .description(parentTransaction != null ? parentTransaction.getDescription() : item.getDescription())
                .date(item.getDate())
                .transactionDate(parentTransaction != null ? parentTransaction.getDate() : null)
                .name(item.getName())
                .categoryId(parentTransaction != null && parentTransaction.getCategory() != null ? parentTransaction.getCategory().getId() : null)
                .categoryName(resolveCategoryName(parentTransaction))
                .accountId(parentTransaction != null && parentTransaction.getAccount() != null ? parentTransaction.getAccount().getId() : null)
                .accountName(parentTransaction != null && parentTransaction.getAccount() != null ? parentTransaction.getAccount().getName() : null)
                .creditCardId(resolveCreditCardId(parentTransaction, item))
                .currentInstallment(item.getCurrentInstallment())
                .totalInstallmentsPlan(item.getTotalInstallmentsPlan())
                .purchaseTotalAmount(purchaseProgress != null ? purchaseProgress.totalAmount() : null)
                .paidInstallments(purchaseProgress != null ? purchaseProgress.paidInstallments() : null)
                .type(item.getType())
                .amount(item.getAmount())
                .originalAmount(composition == null ? null : composition.originalAmount())
                .interestAmount(composition == null ? null : composition.interestAmount())
                .fineAmount(composition == null ? null : composition.fineAmount())
                .surchargeAmount(composition == null ? null : composition.surchargeAmount())
                .discountAmount(composition == null ? null : composition.discountAmount())
                .itemsBaseAmount(purchaseItemsBase)
                .items(showPurchaseItems ? parentTransaction.getItems() : null)
                .itemsOwnerId(parentTransaction == null ? null : parentTransaction.getId())
                .trackItemReceipts(parentTransaction != null && Boolean.TRUE.equals(parentTransaction.getTrackItemReceipts()))
                .itemReceiptsClosed(parentTransaction != null && Boolean.TRUE.equals(parentTransaction.getItemReceiptsClosed()))
                .itemReceiptMovement(parentTransaction != null && parentTransaction.getItemReceiptOwnerId() != null)
                .itemReceiptOwnerId(parentTransaction == null ? null : parentTransaction.getItemReceiptOwnerId())
                .paid(item.getPaid())
                .fixed(fixed)
                .isFixed(fixed)
                .recurrenceRuleId(parentTransaction != null && parentTransaction.getRecurrenceRule() != null
                        ? parentTransaction.getRecurrenceRule().getId()
                        : null)
                .recurrenceFrequency(parentTransaction != null && parentTransaction.getRecurrenceRule() != null
                        ? parentTransaction.getRecurrenceRule().getFrequency()
                        : null)
                .canEdit(!closedOrPaid && !Boolean.TRUE.equals(item.getPaid()) && "PURCHASE".equals(itemKind) && !pendingAdvance)
                .canCorrectAdvance(!closedOrPaid && pendingAdvance)
                .advanceOperationId(item.getAdvanceOperationId())
                .itemKind(itemKind)
                .build();
    }

    private BigDecimal resolvePurchaseItemsBase(Transactions purchase) {
        if (purchase.getItemsBaseAmount() != null) {
            return purchase.getItemsBaseAmount();
        }
        return purchase.getAmounts() == null ? purchase.getAmount() : purchase.getAmounts().originalAmount();
    }

    private record PurchaseInstallmentProgress(BigDecimal totalAmount, int paidInstallments) {
    }

    private String resolveCategoryName(Transactions parentTransaction) {
        if (parentTransaction == null || parentTransaction.getCategory() == null) return null;
        return parentTransaction.getCategory().getName();
    }

    private UUID resolveCreditCardId(Transactions parentTransaction, InstallmentPlan item) {
        if (parentTransaction != null && parentTransaction.getCreditCard() != null) {
            return parentTransaction.getCreditCard().getId();
        }
        if (item.getInvoices() != null && item.getInvoices().getCreditCard() != null) {
            return item.getInvoices().getCreditCard().getId();
        }
        return null;
    }

    private String resolveItemKind(InstallmentPlan item) {
        String name = item.getName() != null ? item.getName() : "";
        if (InvoiceTotalsCalculator.isChargeItem(item)) return item.getType();
        if (isPaymentItem(item)) return "PAYMENT";
        if (name.startsWith("Estorno:")) return "REFUND";
        if (isAdvanceItem(item)) return "INSTALLMENT_ADVANCED";
        if (item.getAmount() != null && item.getAmount().compareTo(BigDecimal.ZERO) < 0) return "ADJUSTMENT";
        return "PURCHASE";
    }

    private boolean isAdvanceItem(InstallmentPlan item) {
        return item.getAdvanceOperationId() != null && item.getAdvanceCorrectedAt() == null;
    }

    private boolean isPendingAdvanceItem(InstallmentPlan item) {
        return item.getDeletedAt() == null && isAdvanceItem(item);
    }

    private boolean isPaymentItem(InstallmentPlan item) {
        return invoiceTotalsCalculator.isPaymentItem(item);
    }

    private String buildAdvanceInstallmentName(String purchaseName) {
        String cleanName = purchaseName != null ? purchaseName.trim() : "";
        if (cleanName.isEmpty()) {
            return "Adiantamento de parcelas";
        }
        if (cleanName.startsWith("Adiantamento de parcelas")) {
            return cleanName;
        }
        return "Adiantamento de parcelas - " + cleanName;
    }

    private String buildAdvanceInstallmentDescription(Invoices invoice) {
        Integer month = invoice != null ? invoice.getMonth() : null;
        Integer year = invoice != null ? invoice.getYear() : null;
        if (month != null && year != null) {
            return String.format("Adiantamento de parcelas da fatura de %02d/%d", month, year);
        }
        return "Adiantamento de parcelas da fatura selecionada";
    }

    private boolean isAdvancePayment(InvoicePaymentRequestDTO request, Invoices invoice, CreditCard card, long paymentDate) {
        if (Boolean.TRUE.equals(request.getAdvancePayment())) {
            return true;
        }
        if (invoice == null || card == null || invoice.getMonth() == null || invoice.getYear() == null) {
            return false;
        }
        LocalDate closeDate = invoiceDateService.calculateCloseDate(card, invoice.getMonth(), invoice.getYear());
        LocalDate paidAt = DateUtils.epochToLocalDate(paymentDate);
        return paidAt.isBefore(closeDate);
    }

    private String buildInvoicePaymentName(CreditCard card, boolean advancePayment) {
        String cardName = card != null && card.getName() != null ? card.getName() : "";
        return (advancePayment ? "Adiantamento Fatura " : "Pagamento Fatura ") + cardName;
    }

    private String buildInvoicePaymentDescription(InvoicePaymentRequestDTO request, Invoices invoice, boolean advancePayment) {
        if (advancePayment) {
            Integer month = invoice != null ? invoice.getMonth() : null;
            Integer year = invoice != null ? invoice.getYear() : null;
            if (month != null && year != null) {
                return String.format("Adiantamento de pagamento da fatura de %02d/%d", month, year);
            }
            return "Adiantamento de pagamento da fatura selecionada";
        }
        return request.getNotes() != null ? request.getNotes() : "";
    }

    private boolean isRefundableItem(InstallmentPlan item) {
        return item.getDeletedAt() == null
                && !InvoiceTotalsCalculator.isChargeItem(item)
                && item.getAmount() != null
                && item.getAmount().compareTo(BigDecimal.ZERO) > 0
                && !Boolean.TRUE.equals(item.getPaid());
    }

    private InvoiceTotalsSummary calculateInvoiceDetailsTotals(Invoices invoice, List<InstallmentPlan> items) {
        return invoiceTotalsCalculator.calculateForDetails(invoice, items);
    }

    private BigDecimal totalChargesOfType(List<InstallmentPlan> items, String type) {
        return items.stream().filter(item -> type.equals(item.getType()))
                .map(InstallmentPlan::getAmount).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * Busca compras parceladas futuras que podem ser trazidas para a fatura selecionada.
     */
    @Override
    public List<AdvanceablePurchaseDTO> getAdvanceablePurchases(UUID cardId, Integer month, Integer year) {
        Users currentUser = SecurityContextUtils.getCurrentUser();

        CreditCard card = creditCardService.findById(cardId).orElseThrow(() -> new BadRequestException("Erro", "Cartão não encontrado."));
        if (!card.getUser().getId().equals(currentUser.getId())) {
            throw new BadRequestException("Acesso Negado", "Cartão não pertence ao usuário autenticado.");
        }

        Optional<Invoices> currentInvoiceOptional = invoicesService.findByCreditCardIdAndMonthAndYear(cardId, month, year);
        if (currentInvoiceOptional.isEmpty()) {
            return List.of();
        }
        Invoices currentInvoice = currentInvoiceOptional.get();
        invoiceDomainValidator.validateInvoiceOwner(currentInvoice, currentUser);
        if (currentInvoice.getExpirationDate() == null) {
            return List.of();
        }

        List<Invoices> futureInvoices = invoicesService.findFutureUnpaidByCardAndDate(
                currentUser.getId(),
                cardId,
                currentInvoice.getExpirationDate()
        );

        if (futureInvoices == null || futureInvoices.isEmpty()) return List.of();

        List<UUID> invoiceIds = futureInvoices.stream().map(Invoices::getId).toList();

        // Fetch all advanceable installments in one query
        List<InstallmentPlan> candidates = installmentPlanService
                .findAdvanceableByInvoiceIdsAndUserId(invoiceIds, currentUser.getId());
        if (candidates == null || candidates.isEmpty()) return List.of();

        List<InstallmentPlan> advanceable = candidates
                .stream()
                .filter(item -> invoiceDomainValidator.isAdvanceableFutureInstallment(item, currentInvoice, currentUser))
                .toList();

        if (advanceable.isEmpty()) return List.of();

        List<AdvanceablePurchaseDTO> result = advanceable.stream()
                .collect(Collectors.groupingBy(InstallmentPlan::getPurchaseId))
                .entrySet().stream()
                .map(e -> {
                    UUID purchaseId = e.getKey();
                    List<InstallmentPlan> plans = e.getValue().stream()
                            .sorted(Comparator.comparing(i -> i.getInvoices().getExpirationDate()))
                            .toList();
                    String name = plans.stream().findFirst().map(InstallmentPlan::getName).orElse("");
                    // remove suffixes like " (1/10)"
                    name = name.replaceAll(" \\([0-9]+/[0-9]+\\)$", "");
                    return AdvanceablePurchaseDTO.builder()
                            .purchaseId(purchaseId)
                            .name(name)
                            .maxInstallmentsAvailable(plans.size())
                            .estimatedAmount(plans.stream()
                                    .map(InstallmentPlan::getAmount)
                                    .filter(amount -> amount != null && amount.compareTo(BigDecimal.ZERO) > 0)
                                    .reduce(BigDecimal.ZERO, BigDecimal::add))
                            .installmentAmounts(plans.stream()
                                    .map(InstallmentPlan::getAmount)
                                    .filter(amount -> amount != null && amount.compareTo(BigDecimal.ZERO) > 0)
                                    .toList())
                            .build();
                })
                .sorted((a, b) -> a.getName().compareToIgnoreCase(b.getName()))
                .collect(Collectors.toList());

        return result;
    }

    /**
     * Cria um item negativo de estorno na fatura e restaura o limite correspondente do cartão.
     */
    @Override
    @Transactional
    public void processRefund(UUID invoiceId, RefundRequestDTO request) {
        invoiceDomainValidator.validateRefundRequest(request);

        Users currentUser = SecurityContextUtils.getCurrentUser();
        Invoices invoice = invoicesService.findByIdOrThrow(invoiceId);
        invoiceDomainValidator.validateInvoiceOwner(invoice, currentUser);

        InstallmentPlan original = installmentPlanService.findByIdAndUserIdOrThrow(request.getInstallmentId(), currentUser.getId());

        if (original.getInvoices() == null || !original.getInvoices().getId().equals(invoice.getId())) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Parcela não pertence à fatura informada.");
        }
        if (InvoiceTotalsCalculator.isChargeItem(original)
                || original.getAmount() == null || original.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "A parcela informada não permite estorno.");
        }
        if (original.getPurchaseId() == null) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Parcela sem compra de origem para estornar.");
        }

        BigDecimal alreadyRefunded = installmentPlanService.findByPurchaseIdAndUserId(original.getPurchaseId(), currentUser.getId()).stream()
                .filter(i -> i.getDeletedAt() == null)
                .filter(i -> i.getInvoices() != null && i.getInvoices().getId().equals(invoice.getId()))
                .filter(i -> i.getAmount() != null && i.getAmount().compareTo(BigDecimal.ZERO) < 0)
                .map(i -> i.getAmount().abs())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal refundableAmount = original.getAmount().abs().subtract(alreadyRefunded);
        if (request.getRefundAmount().compareTo(refundableAmount) > 0) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "O valor do estorno ultrapassa o saldo disponível da parcela.");
        }

        BigDecimal refundAmount = request.getRefundAmount().abs().negate();

        InstallmentPlan reversal = InstallmentPlan.builder()
                .id(ID.generate())
                .date(DateUtils.getEpochNow())
                .name("Estorno: " + original.getName())
                .description(original.getDescription())
                .type(TransactionType.RECEITA.name())
                .amount(refundAmount)
                .totalInstallmentsPlan(1)
                .currentInstallment(1)
                .fixed(false)
                .paid(false)
                .purchaseId(original.getPurchaseId())
                .enabled(true)
                .createdAt(DateUtils.getEpochNow())
                .user(original.getUser())
                .invoices(invoice)
                .build();

        installmentPlanService.save(reversal);

        invoice.setAmount(invoiceTotalsCalculator.valueOrZero(invoice.getAmount()).add(reversal.getAmount()));
        invoicesService.save(invoice);

        CreditCard card = invoiceDomainValidator.requireInvoiceCard(invoice);
        card.restoreLimit(request.getRefundAmount().abs());
        creditCardService.updateLimit(card);
    }

    /**
     * Move parcelas futuras da compra para a fatura atual, aplicando desconto opcional antes de salvar alterações.
     */
    @Override
    @Transactional
    public void advanceInstallments(UUID invoiceId, AdvanceRequestDTO request) {
        invoiceDomainValidator.validateAdvanceRequest(request);

        Users currentUser = SecurityContextUtils.getCurrentUser();
        Invoices currentInvoice = invoicesService.findByIdOrThrow(invoiceId);
        invoiceDomainValidator.validateInvoiceOwner(currentInvoice, currentUser);

        int limitToAdvance = request.getQuantityToAdvance() != null && request.getQuantityToAdvance() > 0 ? request.getQuantityToAdvance() : 1;

        List<InstallmentPlan> availableFutureInstallments = installmentPlanService.findByPurchaseIdAndUserId(request.getPurchaseId(), currentUser.getId()).stream()
                .filter(i -> invoiceDomainValidator.isAdvanceableFutureInstallment(i, currentInvoice, currentUser))
                .sorted(Comparator.comparing(i -> i.getInvoices().getExpirationDate()))
                .collect(Collectors.toList());

        if (availableFutureInstallments.isEmpty()) {
            throw new BadRequestException("Aviso", "Não existem parcelas futuras pendentes para adiantar.");
        }
        if (limitToAdvance > availableFutureInstallments.size()) {
            throw new BadRequestException("Aviso", "Quantidade de parcelas para adiantar maior que o disponível.");
        }
        List<InstallmentPlan> futureInstallments = availableFutureInstallments.stream()
                .limit(limitToAdvance)
                .collect(Collectors.toList());

        BigDecimal totalAdvanced = futureInstallments.stream()
                .map(InstallmentPlan::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (request.getDiscountAmount() != null && request.getDiscountAmount().compareTo(totalAdvanced) > 0) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "O desconto não pode ser maior que o total adiantado.");
        }

        UUID advanceOperationId = ID.generate();
        long now = DateUtils.getEpochNow();
        Map<UUID, Invoices> invoicesToSave = new HashMap<>();

        for (InstallmentPlan inst : futureInstallments) {
            Invoices oldInv = inst.getInvoices();
            oldInv.setAmount(invoiceTotalsCalculator.valueOrZero(oldInv.getAmount()).subtract(inst.getAmount()));
            invoicesToSave.put(oldInv.getId(), oldInv);

            String originalName = inst.getName();
            inst.setAdvanceOperationId(advanceOperationId);
            inst.setAdvancedFromInvoice(oldInv);
            inst.setInvoices(currentInvoice);
            inst.setDate(currentInvoice.getExpirationDate());
            inst.setName(buildAdvanceInstallmentName(originalName));
            inst.setDescription(buildAdvanceInstallmentDescription(currentInvoice));
        }

        if (!invoicesToSave.isEmpty()) {
            invoicesService.saveAll(invoicesToSave.values().stream().toList());
        }
        installmentPlanService.saveAll(futureInstallments);

        if (request.getDiscountAmount() != null && request.getDiscountAmount().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal discount = request.getDiscountAmount().abs().negate();

            InstallmentPlan discountPlan = InstallmentPlan.builder()
                    .id(ID.generate())
                    .date(now)
                    .name("Desconto Adiantamento")
                    .description(buildAdvanceInstallmentDescription(currentInvoice))
                    .type(TransactionType.RECEITA.name())
                    .amount(discount)
                    .totalInstallmentsPlan(1)
                    .currentInstallment(1)
                    .fixed(false)
                    .paid(false)
                    .purchaseId(request.getPurchaseId())
                    .advanceOperationId(advanceOperationId)
                    .enabled(true)
                    .createdAt(now)
                    .user(currentInvoice.getUser())
                    .invoices(currentInvoice)
                    .build();

            installmentPlanService.save(discountPlan);

            totalAdvanced = totalAdvanced.add(discount);

            CreditCard card = invoiceDomainValidator.requireInvoiceCard(currentInvoice);
            card.restoreLimit(request.getDiscountAmount().abs());
            creditCardService.updateLimit(card);
        }

        currentInvoice.setAmount(invoiceTotalsCalculator.valueOrZero(currentInvoice.getAmount()).add(totalAdvanced));
        invoicesService.save(currentInvoice);
    }

    /**
     * Corrige uma operacao de adiantamento ainda reversivel, devolvendo parcelas para as faturas originais.
     */
    @Override
    @Transactional
    public InvoiceDetailsDTO correctAdvance(UUID invoiceId, UUID operationId) {
        if (operationId == null) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Operação de adiantamento não informada.");
        }

        Invoices targetInvoice = resolveEditableInvoice(invoiceId);
        Users currentUser = SecurityContextUtils.getCurrentUser();

        List<InstallmentPlan> operationItems = installmentPlanService
                .findByAdvanceOperationIdAndUserIdForUpdate(operationId, currentUser.getId());
        if (operationItems.isEmpty()) {
            throw new EntityNotFoundException(ConstsMessages.ERROR_TITLE, "Operação de adiantamento não encontrada.");
        }
        if (operationItems.stream().allMatch(item -> item.getAdvanceCorrectedAt() != null)) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Este adiantamento já foi corrigido.");
        }

        List<InstallmentPlan> activeOperationItems = operationItems.stream()
                .filter(item -> item.getDeletedAt() == null)
                .toList();
        if (activeOperationItems.isEmpty()) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Este adiantamento não pode mais ser corrigido.");
        }
        if (activeOperationItems.stream().anyMatch(item -> item.getInvoices() == null || !item.getInvoices().getId().equals(targetInvoice.getId()))) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Operação de adiantamento não pertence à fatura informada.");
        }
        if (activeOperationItems.stream().anyMatch(item -> Boolean.TRUE.equals(item.getPaid()))) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Adiantamento com parcela paga não pode ser corrigido.");
        }

        List<InstallmentPlan> invoiceItems = installmentPlanService.findByInvoiceIdAndUserId(targetInvoice.getId(), currentUser.getId());
        boolean hasPayment = invoiceItems.stream()
                .filter(item -> item.getDeletedAt() == null)
                .anyMatch(this::isPaymentItem);
        if (hasPayment) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Adiantamento não pode ser corrigido após pagamento da fatura.");
        }

        List<InstallmentPlan> movedInstallments = activeOperationItems.stream()
                .filter(item -> item.getAmount() != null && item.getAmount().compareTo(BigDecimal.ZERO) > 0)
                .toList();
        InstallmentPlan discountItem = activeOperationItems.stream()
                .filter(item -> item.getAmount() != null && item.getAmount().compareTo(BigDecimal.ZERO) < 0)
                .findFirst()
                .orElse(null);
        if (movedInstallments.isEmpty()) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Operação de adiantamento sem parcelas identificáveis.");
        }
        if (movedInstallments.stream().anyMatch(item -> item.getAdvancedFromInvoice() == null)) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Operação de adiantamento sem vínculo com fatura original.");
        }

        long now = DateUtils.getEpochNow();
        Map<UUID, Invoices> invoicesToSave = new HashMap<>();
        BigDecimal amountToRemoveFromTarget = BigDecimal.ZERO;

        for (InstallmentPlan installment : movedInstallments) {
            Invoices originalInvoice = installment.getAdvancedFromInvoice();
            invoiceDomainValidator.validateInvoiceOwner(originalInvoice, currentUser);
            invoiceDomainValidator.validateEditableInvoice(originalInvoice);

            amountToRemoveFromTarget = amountToRemoveFromTarget.add(installment.getAmount());
            originalInvoice.setAmount(invoiceTotalsCalculator.valueOrZero(originalInvoice.getAmount()).add(installment.getAmount()));
            invoicesToSave.put(originalInvoice.getId(), originalInvoice);

            installment.setInvoices(originalInvoice);
            installment.setDate(originalInvoice.getExpirationDate());
            installment.setAdvanceCorrectedAt(now);
            installment.setUpdatedAt(now);
        }

        targetInvoice.setAmount(invoiceTotalsCalculator.valueOrZero(targetInvoice.getAmount()).subtract(amountToRemoveFromTarget));
        if (discountItem != null) {
            BigDecimal discount = discountItem.getAmount().abs();
            discountItem.setDeletedAt(now);
            discountItem.setAdvanceCorrectedAt(now);
            discountItem.setUpdatedAt(now);
            targetInvoice.setAmount(invoiceTotalsCalculator.valueOrZero(targetInvoice.getAmount()).add(discount));

            CreditCard card = invoiceDomainValidator.requireInvoiceCard(targetInvoice);
            card.consumeLimit(discount);
            creditCardService.updateLimit(card);
        }
        targetInvoice.setUpdatedAt(now);
        invoicesToSave.put(targetInvoice.getId(), targetInvoice);

        installmentPlanService.saveAll(operationItems);
        invoicesService.saveAll(invoicesToSave.values().stream().toList());
        return refreshInvoiceDetails(targetInvoice);
    }

    /**
     * Atualiza uma parcela pela rota de fatura, validando vínculo com a fatura antes de delegar o escopo ao fluxo de transações.
     */
    @Override
    @Transactional
    public InvoiceDetailsDTO updateInvoiceItem(UUID invoiceId, UUID installmentId, TransactionDTO request, OperationScope operationScope) {
        Invoices invoice = resolveEditableInvoice(invoiceId);
        InstallmentPlan installment = resolveInvoiceInstallment(invoice, installmentId);

        transactionService.updateTransactionDTO(installment.getId(), request, operationScope);
        return refreshInvoiceDetails(invoice);
    }

    /**
     * Remove uma parcela pela rota de fatura, respeitando ONLY_THIS, FROM_THIS_FORWARD ou ALL.
     */
    @Override
    @Transactional
    public InvoiceDetailsDTO deleteInvoiceItem(UUID invoiceId, UUID installmentId, OperationScope operationScope) {
        invoicesService.lockPaymentsForUser(SecurityContextUtils.getCurrentUser().getId());
        Invoices invoice = resolveEditableInvoice(invoiceId);
        InstallmentPlan installment = resolveInvoiceInstallment(invoice, installmentId);

        transactionService.softDelete(installment.getId(), operationScope);
        return refreshInvoiceDetails(invoice);
    }

    /**
     * Cancela a compra inteira a partir do purchaseId quando a compra pertence à fatura e não possui parcelas pagas.
     */
    @Override
    @Transactional
    public InvoiceDetailsDTO cancelPurchase(UUID invoiceId, UUID purchaseId) {
        Invoices invoice = resolveEditableInvoice(invoiceId);
        Users currentUser = SecurityContextUtils.getCurrentUser();

        List<InstallmentPlan> installments = installmentPlanService.findActiveByPurchaseIdAndUserId(purchaseId, currentUser.getId()).stream()
                .sorted(Comparator.comparing(InstallmentPlan::getCurrentInstallment))
                .toList();

        if (installments.isEmpty()) {
            throw new EntityNotFoundException(ConstsMessages.ERROR_TITLE, "Compra não encontrada.");
        }
        boolean belongsToInvoice = installments.stream()
                .anyMatch(installment -> !InvoiceTotalsCalculator.isChargeItem(installment) && !isPaymentItem(installment)
                        && installment.getInvoices() != null && installment.getInvoices().getId().equals(invoice.getId()));
        if (!belongsToInvoice) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Compra não pertence à fatura informada.");
        }

        InstallmentPlan reference = installments.get(0);
        transactionService.softDelete(reference.getId(), OperationScope.ALL);
        return refreshInvoiceDetails(invoice);
    }

    /**
     * Registra pagamento total ou parcial da fatura, movimentando conta origem, conta do cartão, limite e item de crédito.
     */
    @Override
    @Transactional
    public InvoiceDetailsDTO processPayment(UUID invoiceId, InvoicePaymentRequestDTO request) {
        invoiceDomainValidator.validatePaymentRequest(request);

        Users currentUser = SecurityContextUtils.getCurrentUser();
        invoicesService.lockPaymentsForUser(currentUser.getId());
        entitlementGuard.reconcileForMutation(currentUser);
        Invoices invoice = invoicesService.findByIdOrThrow(invoiceId);
        invoiceDomainValidator.validateInvoiceOwner(invoice, currentUser);

        List<InstallmentPlan> currentItems = installmentPlanService.findByInvoiceIdAndUserId(invoice.getId(), currentUser.getId()).stream()
                .filter(p -> p.getDeletedAt() == null)
                .collect(Collectors.toList());
        InvoiceTotalsSummary currentTotals = invoiceTotalsCalculator.calculate(currentItems);
        if (currentTotals.openAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Fatura não possui saldo em aberto.");
        }
        if (request.getAmount().compareTo(currentTotals.openAmount()) > 0) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "O pagamento não pode ser maior que o saldo em aberto.");
        }
        BigDecimal principal = request.getAmount();
        BigDecimal interest = invoiceTotalsCalculator.valueOrZero(request.getInterestAmount());
        BigDecimal fine = invoiceTotalsCalculator.valueOrZero(request.getFineAmount());
        BigDecimal surcharge = invoiceTotalsCalculator.valueOrZero(request.getSurchargeAmount());
        BigDecimal discount = invoiceTotalsCalculator.valueOrZero(request.getDiscountAmount());
        TransactionAmounts paymentAmounts = new TransactionAmounts(principal, interest, fine, surcharge, discount);
        BigDecimal paidTotal = paymentAmounts.effectiveAmount();
        if (paidTotal.signum() < 0) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "O desconto não pode superar o principal mais os acréscimos.");
        }
        if (paidTotal.precision() - paidTotal.scale() > 36) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "O valor final excede o máximo permitido.");
        }

        Accounts sourceAccount = accountsService.findByIdOrThrow(request.getAccountId());
        invoiceDomainValidator.validatePaymentSourceAccount(sourceAccount, currentUser);
        entitlementGuard.requireAvailable(sourceAccount);

        CreditCard card = invoiceDomainValidator.requireInvoiceCard(invoice);
        Accounts cardAccount = invoiceDomainValidator.requireCardAccount(card);
        Category category = findPaymentCategory(currentUser);
        long now = DateUtils.getEpochNow();
        long paymentDate = request.getPaymentDate() != null ? request.getPaymentDate() : now;
        boolean advancePayment = isAdvancePayment(request, invoice, card, paymentDate);
        String notes = buildInvoicePaymentDescription(request, invoice, advancePayment);

        Transactions paymentOut = Transactions.builder()
                .id(ID.generate())
                .name(buildInvoicePaymentName(card, advancePayment))
                .description(notes)
                .type(TransactionType.PAGAMENTO_FATURA)
                .amount(paidTotal)
                .amounts(paymentAmounts.hasAdjustments() ? paymentAmounts : null)
                .fixed(false)
                .paid(true)
                .enabled(true)
                .createdAt(now)
                .date(paymentDate)
                .account(sourceAccount)
                .category(category)
                .user(currentUser)
                .targetInvoice(invoice)
                .creditCard(card)
                .build();

        Transactions paymentIn = Transactions.builder()
                .id(ID.generate())
                .name(advancePayment ? "Recebimento de Adiantamento" : "Recebimento de Fatura")
                .description(notes)
                .type(TransactionType.TRANSFERENCIA_ENTRADA)
                .amount(principal)
                .fixed(false)
                .paid(true)
                .enabled(true)
                .createdAt(now)
                .date(paymentDate)
                .account(cardAccount)
                .category(category)
                .user(currentUser)
                .targetInvoice(invoice)
                .creditCard(card)
                .parentTransaction(paymentOut)
                .build();

        List<Transactions> savedPayments = transactionRepository.saveAll(List.of(paymentOut, paymentIn));

        sourceAccount.debit(paidTotal);
        accountsService.update(sourceAccount);
        cardAccount.credit(principal);
        accountsService.update(cardAccount);

        BigDecimal previousLimit = card.getCurrentLimit();
        card.restoreLimit(principal);
        BigDecimal restoredLimit = card.getCurrentLimit().subtract(previousLimit).max(BigDecimal.ZERO);
        creditCardService.updateLimit(card);

        InstallmentPlan paymentCredit = InstallmentPlan.builder()
                .id(ID.generate())
                .date(paymentDate)
                .name(advancePayment ? "Adiantamento Recebido" : "Pagamento Recebido")
                .description(notes)
                .type(TransactionType.RECEITA.name())
                .amount(paidTotal.negate())
                .invoiceLimitRestored(restoredLimit)
                .totalInstallmentsPlan(1)
                .currentInstallment(1)
                .fixed(false)
                .paid(true)
                .purchaseId(paymentOut.getId())
                .enabled(true)
                .createdAt(now)
                .user(currentUser)
                .invoices(invoice)
                .build();

        List<InstallmentPlan> updatedItems = currentItems;
        if (interest.signum() > 0) {
            updatedItems.add(saveInvoiceCharge(paymentOut, InvoiceTotalsCalculator.INTEREST_TYPE, "Juros da fatura", interest));
        }
        if (fine.signum() > 0) {
            updatedItems.add(saveInvoiceCharge(paymentOut, InvoiceTotalsCalculator.FINE_TYPE, "Multa da fatura", fine));
        }
        if (surcharge.signum() > 0) {
            updatedItems.add(saveInvoiceCharge(paymentOut, InvoiceTotalsCalculator.SURCHARGE_TYPE, "Outros acréscimos da fatura", surcharge));
        }
        if (discount.signum() > 0) {
            updatedItems.add(saveInvoiceCharge(paymentOut, InvoiceTotalsCalculator.DISCOUNT_TYPE, "Desconto da fatura", discount.negate()));
        }
        installmentPlanService.save(paymentCredit);
        updatedItems.add(paymentCredit);
        InvoiceTotalsSummary updatedTotals = invoiceTotalsCalculator.calculate(updatedItems);

        invoice.setAmount(updatedTotals.openAmount());
        invoice.setTransaction(savedPayments.get(0));
        if (updatedTotals.openAmount().compareTo(BigDecimal.ZERO) <= 0) {
            invoice.setPaid(true);
            updatedItems.forEach(inst -> inst.setPaid(true));
            installmentPlanService.saveAll(updatedItems);
        } else {
            invoice.setPaid(false);
        }
        invoicesService.save(invoice);

        return getInvoiceDetails(card.getId(), invoice.getMonth(), invoice.getYear())
                .orElseThrow(() -> new EntityNotFoundException(ConstsMessages.ERROR_TITLE, "Fatura não encontrada."));
    }

    private InstallmentPlan saveInvoiceCharge(Transactions payment, String type, String name, BigDecimal amount) {
        InstallmentPlan charge = InstallmentPlan.builder()
                .id(ID.generate()).date(payment.getDate()).createdAt(payment.getCreatedAt())
                .name(name).type(type).amount(amount).totalInstallmentsPlan(1).currentInstallment(1)
                .fixed(false).paid(true).enabled(true).purchaseId(payment.getId())
                .user(payment.getUser()).invoices(payment.getTargetInvoice()).build();
        installmentPlanService.save(charge);
        return charge;
    }

    /**
     * Cancela um pagamento de fatura e reverte os impactos em saldos, limite e itens de pagamento.
     */
    @Override
    @Transactional
    public InvoiceDetailsDTO cancelPayment(UUID paymentTransactionId) {
        Users currentUser = SecurityContextUtils.getCurrentUser();
        invoicesService.lockPaymentsForUser(currentUser.getId());
        Transactions payment = findInvoicePaymentTransaction(paymentTransactionId);

        if (payment.getDeletedAt() != null) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Este pagamento já foi cancelado.");
        }
        if (!payment.getUser().getId().equals(currentUser.getId())) {
            throw new BadRequestException(ConstsMessages.ACCESS_DENIED_TITLE, ConstsMessages.NO_PERMISSION_TRANSACTION);
        }
        if (payment.getType() != TransactionType.PAGAMENTO_FATURA || payment.getTargetInvoice() == null) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Este lançamento não é um pagamento de fatura.");
        }

        Invoices invoice = payment.getTargetInvoice();
        if (invoice.getDeletedAt() != null) {
            throw new EntityNotFoundException(ConstsMessages.ERROR_TITLE, "Fatura vinculada não encontrada.");
        }
        if (!invoice.getUser().getId().equals(currentUser.getId())) {
            throw new BadRequestException(ConstsMessages.ACCESS_DENIED_TITLE, "Fatura não pertence ao usuário autenticado.");
        }
        if (payment.getAccount() == null || payment.getAccount().getDeletedAt() != null) {
            throw new EntityNotFoundException(ConstsMessages.ERROR_TITLE, "Conta vinculada não encontrada.");
        }

        Transactions paymentIn = transactionRepository.findTransferChildByParentId(payment.getId())
                .orElse(null);
        if (paymentIn != null && (paymentIn.getAccount() == null || paymentIn.getAccount().getDeletedAt() != null)) {
            throw new EntityNotFoundException(ConstsMessages.ERROR_TITLE, "Conta vinculada não encontrada.");
        }

        try {
            long now = DateUtils.getEpochNow();
            List<InstallmentPlan> cancelledPaymentItems = installmentPlanService.findByPurchaseIdAndUserId(payment.getId(), currentUser.getId()).stream()
                    .filter(item -> isPaymentItem(item) || InvoiceTotalsCalculator.isChargeItem(item))
                    .filter(item -> item.getDeletedAt() == null)
                    .collect(Collectors.toList());
            BigDecimal restoredLimit = cancelledPaymentItems.stream().filter(this::isPaymentItem)
                    .map(InstallmentPlan::getInvoiceLimitRestored).filter(Objects::nonNull).findFirst().orElse(null);
            reversePaymentBalance(payment, paymentIn, restoredLimit);
            if (!cancelledPaymentItems.isEmpty()) {
                cancelledPaymentItems.forEach(item -> item.setDeletedAt(now));
                installmentPlanService.saveAll(cancelledPaymentItems);
            }

            List<InstallmentPlan> invoiceItems = installmentPlanService.findByInvoiceIdAndUserId(invoice.getId(), currentUser.getId());

            payment.setDeletedAt(now);
            if (paymentIn != null) {
                paymentIn.setDeletedAt(now);
                transactionRepository.saveAll(List.of(payment, paymentIn));
            } else {
                transactionRepository.save(payment);
            }

            List<InstallmentPlan> activeItems = invoiceItems.stream()
                    .filter(item -> item.getDeletedAt() == null)
                    .collect(Collectors.toList());
            InvoiceTotalsSummary totals = invoiceTotalsCalculator.calculate(activeItems);

            invoice.setAmount(totals.openAmount());
            if (Boolean.TRUE.equals(invoice.getPaid()) && totals.openAmount().signum() > 0) {
                List<InstallmentPlan> reopenedPurchases = activeItems.stream()
                        .filter(item -> TransactionType.DESPESA.name().equals(item.getType()))
                        .filter(item -> item.getAmount() != null && item.getAmount().signum() > 0)
                        .filter(item -> Boolean.TRUE.equals(item.getPaid()))
                        .toList();
                reopenedPurchases.forEach(item -> item.setPaid(false));
                if (!reopenedPurchases.isEmpty()) installmentPlanService.saveAll(reopenedPurchases);
            }
            if (invoice.getTransaction() != null && invoice.getTransaction().getId().equals(payment.getId())) {
                invoice.setTransaction(null);
            }
            invoice.setPaid(totals.openAmount().compareTo(BigDecimal.ZERO) <= 0);
            invoicesService.save(invoice);

            return getInvoiceDetails(invoice.getCreditCard().getId(), invoice.getMonth(), invoice.getYear())
                    .orElseThrow(() -> new EntityNotFoundException(ConstsMessages.ERROR_TITLE, "Fatura não encontrada."));
        } catch (BadRequestException | EntityNotFoundException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Não foi possível cancelar o pagamento da fatura.");
        }
    }

    private Transactions findInvoicePaymentTransaction(UUID paymentOrInstallmentId) {
        Optional<Transactions> transaction = transactionRepository.findByIdIncludingDeleted(paymentOrInstallmentId);
        if (transaction.isPresent()) {
            return transaction.get();
        }

        InstallmentPlan paymentItem = installmentPlanService.findById(paymentOrInstallmentId)
                .orElseThrow(() -> new EntityNotFoundException(ConstsMessages.ERROR_TITLE, "Pagamento de fatura não encontrado."));

        if (!isPaymentItem(paymentItem) || paymentItem.getPurchaseId() == null) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Este lançamento não é um pagamento de fatura.");
        }

        return transactionRepository.findByIdIncludingDeleted(paymentItem.getPurchaseId())
                .orElseThrow(() -> new EntityNotFoundException(ConstsMessages.ERROR_TITLE, "Pagamento de fatura não encontrado."));
    }

    private Invoices resolveEditableInvoice(UUID invoiceId) {
        Users currentUser = SecurityContextUtils.getCurrentUser();
        Invoices invoice = invoicesService.findByIdOrThrow(invoiceId);
        invoiceDomainValidator.validateInvoiceOwner(invoice, currentUser);
        invoiceDomainValidator.validateEditableInvoice(invoice);
        return invoice;
    }

    private InstallmentPlan resolveInvoiceInstallment(Invoices invoice, UUID installmentId) {
        Users currentUser = SecurityContextUtils.getCurrentUser();
        InstallmentPlan installment = installmentPlanService.findByIdAndUserIdOrThrow(installmentId, currentUser.getId());

        if (installment.getInvoices() == null || !installment.getInvoices().getId().equals(invoice.getId())) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Parcela não pertence à fatura informada.");
        }
        invoiceDomainValidator.validateEditableInstallment(installment);
        if (InvoiceTotalsCalculator.isChargeItem(installment)) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Cancele o pagamento vinculado para desfazer os encargos da fatura.");
        }
        if (isPendingAdvanceItem(installment)) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Use a correção de adiantamento para alterar esta operação.");
        }
        return installment;
    }

    private InvoiceDetailsDTO refreshInvoiceDetails(Invoices invoice) {
        Invoices refreshedInvoice = invoicesService.findByIdOrThrow(invoice.getId());
        return getInvoiceDetails(refreshedInvoice.getCreditCard().getId(), refreshedInvoice.getMonth(), refreshedInvoice.getYear())
                .orElseThrow(() -> new EntityNotFoundException(ConstsMessages.ERROR_TITLE, "Fatura não encontrada."));
    }

    private void reversePaymentBalance(Transactions payment, Transactions paymentIn, BigDecimal restoredLimit) {
        BigDecimal amount = invoiceTotalsCalculator.valueOrZero(payment.getAmount());
        BigDecimal principal = paymentIn != null ? invoiceTotalsCalculator.valueOrZero(paymentIn.getAmount())
                : payment.getAmounts() != null ? payment.getAmounts().originalAmount() : amount;

        if (Boolean.TRUE.equals(payment.getPaid())) {
            Accounts sourceAccount = payment.getAccount();
            sourceAccount.credit(amount);
            accountsService.update(sourceAccount);
        }

        if (paymentIn != null && Boolean.TRUE.equals(paymentIn.getPaid())) {
            Accounts cardAccount = paymentIn.getAccount();
            cardAccount.debit(principal);
            accountsService.update(cardAccount);
        }

        CreditCard card = payment.getCreditCard() != null ? payment.getCreditCard() : payment.getTargetInvoice().getCreditCard();
        if (card == null || card.getDeletedAt() != null) {
            throw new EntityNotFoundException(ConstsMessages.ERROR_TITLE, "Fatura vinculada não encontrada.");
        }
        if (Boolean.TRUE.equals(payment.getPaid())) {
            card.setCurrentLimit(card.getCurrentLimit().subtract(restoredLimit == null ? principal : restoredLimit));
            creditCardService.updateLimit(card);
        }
    }

    private Category findPaymentCategory(Users user) {
        try {
            return categoryService.findCategoryByUserAndName(user, "Transfêrencia");
        } catch (RuntimeException ignored) {
            return categoryService.findCategoryByUserAndName(user, "Reajuste de Saldo");
        }
    }

}

