package com.cainanbt.softwares.controleja.services.transactions;

import com.cainanbt.softwares.controleja.dtos.dashboard.DashboardAlertDTO;
import com.cainanbt.softwares.controleja.controller.ItemReceiptController.Completion;
import com.cainanbt.softwares.controleja.dtos.*;
import com.cainanbt.softwares.controleja.entities.*;
import com.cainanbt.softwares.controleja.entities.TransactionItemReceipt.Allocation;
import com.cainanbt.softwares.controleja.enums.*;
import com.cainanbt.softwares.controleja.exceptions.models.BadRequestException;
import com.cainanbt.softwares.controleja.repositories.*;
import com.cainanbt.softwares.controleja.services.*;
import com.cainanbt.softwares.controleja.services.entitlements.EntitlementMutationGuard;
import com.cainanbt.softwares.controleja.utils.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.math.BigDecimal;
import java.util.*;

/** The user lock serializes receipts with payments, edits, deletion and refunds. */
@Service @RequiredArgsConstructor @Transactional
public class ItemReceiptService {
    private final TransactionRepository transactions;
    private final TransactionItemReceiptRepository receipts;
    private final AccountsService accounts;
    private final CategoryRepository categories;
    private final InstallmentPlanService installments;
    private final InvoicesService invoices;
    private final EntitlementMutationGuard entitlements;

    public Map<String,Object> summary(UUID id) { return describe(owner(id)); }

    public Map<String,Object> tracking(UUID id, boolean enabled) {
        Transactions owner = owner(id);
        setTracking(owner,enabled);
        return describe(owner);
    }

    public void setTracking(Transactions owner, boolean enabled) {
        if (!TransactionComposition.supports(owner.getType()) || owner.getItemReceiptOwnerId()!=null) fail("Este lançamento não aceita controle de recebimentos.");
        if (Boolean.TRUE.equals(owner.getTrackItemReceipts())==enabled) return;
        if (hasActive(owner)) fail("Estorne os recebimentos antes de desativar o controle.");
        List<Transactions> series = series(owner);
        if (enabled && owner.getType()==TransactionType.RECEITA && series.stream().anyMatch(t -> Boolean.TRUE.equals(t.getPaid())))
            fail("Estorne explicitamente a receita já recebida antes de ativar este controle.");
        TransactionComposition.applyItems(owner,owner.getItems(),limit(owner));
        for (Transactions tx:series) {
            tx.setTrackItemReceipts(enabled);
            tx.setItemReceiptsClosed(false);
            tx.setItemReceiptsAppliedAmount(BigDecimal.ZERO);
        }
        validateComposition(owner);
        transactions.saveAll(series);
    }

    public void validateComposition(Transactions owner) {
        if(Boolean.TRUE.equals(owner.getTrackItemReceipts()) && detailed(owner).compareTo(limit(owner))>0)
            fail("Os itens excedem o valor final após os descontos. Reduza o detalhamento antes de ativar o controle de recebimentos.");
    }

    public Map<String,Object> receive(UUID id, ItemReceiptDTO dto) {
        Transactions owner=owner(id);
        TransactionItemReceipt old=receipts.findByUserIdAndRequestId(owner.getUser().getId(),dto.requestId()).orElse(null);
        if (old!=null) {
            if (!old.getOwner().getId().equals(owner.getId()) || !old.getKind().equals("RECEIPT") || !Objects.equals(old.getItemId(),dto.itemId())
                || old.getAmount().compareTo(dto.amount())!=0 || !Objects.equals(old.getRequestAccountId(),dto.accountId()) || !Objects.equals(old.getDate(),dto.date())) conflict();
            return describe(owner);
        }
        requireOpen(owner);
        BigDecimal remaining = expected(owner).subtract(received(owner));
        List<Allocation> allocations=new ArrayList<>();
        if (dto.itemId()!=null) {
            TransactionItemDTO item=items(owner).stream().filter(i->dto.itemId().equals(i.id())).findFirst().orElseThrow(()->bad("Item não encontrado neste lançamento."));
            BigDecimal pending=item.amount().subtract(receivedItem(owner,item.id()));
            if(dto.amount().compareTo(pending)>0) fail("O recebimento excede o valor restante deste item.");
            allocations.add(new Allocation(item.id(),dto.amount()));
        } else {
            if (owner.getType()!=TransactionType.RECEITA) fail("Selecione o item recebido.");
            BigDecimal unassigned = expected(owner).subtract(detailed(owner)).subtract(unassignedReceived(owner));
            if(dto.amount().compareTo(unassigned)>0) fail("O recebimento excede o restante sem item.");
        }
        if(dto.amount().compareTo(remaining)>0) fail("O recebimento excede o valor restante do lançamento.");
        post(owner,dto.requestId(),dto.itemId(),dto.accountId(),dto.amount(),dto.date(),"RECEIPT",allocations);
        refresh(owner);
        return describe(owner);
    }

    public Map<String,Object> complete(UUID id, Completion dto) {
        Transactions owner=owner(id);
        TransactionItemReceipt old=receipts.findByUserIdAndRequestId(owner.getUser().getId(),dto.requestId()).orElse(null);
        if(old!=null) {
            if(!old.getKind().equals("COMPLETE") || !old.getOwner().getId().equals(owner.getId())
                || !Objects.equals(old.getDate(),dto.date()) || !Objects.equals(old.getRequestAccountId(),dto.accountId())) conflict();
            return describe(owner);
        }
        requireOpen(owner);
        BigDecimal pending=expected(owner).subtract(received(owner));
        if(owner.getType()==TransactionType.DESPESA && pending.signum()>0) fail("Ainda há itens pendentes de recebimento.");
        List<Allocation> allocations=new ArrayList<>();
        if(pending.signum()>0) {
            if(dto.accountId()==null || dto.date()==null) fail("Informe a conta e a data para receber o valor restante.");
            Map<UUID,BigDecimal> totals=allocationTotals(history(owner));
            for(TransactionItemDTO item:items(owner)) {
                BigDecimal part=item.amount().subtract(totals.getOrDefault(item.id(),BigDecimal.ZERO));
                if(part.signum()>0) allocations.add(new Allocation(item.id(),part));
            }
            if(allocations.stream().map(Allocation::amount).reduce(BigDecimal.ZERO,BigDecimal::add).compareTo(pending)>0)
                fail("Os itens excedem o restante disponível para recebimento.");
        }
        post(owner,dto.requestId(),null,dto.accountId(),pending,dto.date(),"COMPLETE",allocations);
        for(Transactions tx:series(owner)) {
            tx.setItemReceiptsClosed(true);
            if(owner.getType()==TransactionType.RECEITA) tx.setPaid(true);
        }
        refresh(owner);
        return describe(owner);
    }

    public Map<String,Object> reverse(UUID id, UUID receiptId) {
        Transactions owner=owner(id);
        TransactionItemReceipt receipt=receipts.findById(receiptId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        if(!receipt.getOwner().getId().equals(owner.getId()) || !receipt.getUser().getId().equals(owner.getUser().getId())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(receipt.getReversedAt()!=null) return describe(owner);
        if(receipt.getAmount().signum()==0) fail("Este registro é uma confirmação sem movimentação financeira.");
        if(receipt.getAccount()==null || receipt.getMovement()==null)
            fail("O recebimento está sem a conta ou o movimento original. Não foi possível estornar com segurança.");
        receipt.getAccount().debit(receipt.getAmount());
        accounts.update(receipt.getAccount());
        Transactions movement=receipt.getMovement();
        movement.setDeletedAt(DateUtils.getEpochNow());
        movement.setPaid(false);
        transactions.save(movement);
        receipt.setReversedAt(DateUtils.getEpochNow());
        receipts.save(receipt);
        for(Transactions tx:series(owner)) {
            tx.setItemReceiptsClosed(false);
            if(owner.getType()==TransactionType.RECEITA) tx.setPaid(false);
        }
        refresh(owner);
        return describe(owner);
    }

    private void post(Transactions owner, UUID requestId, UUID itemId, UUID accountId, BigDecimal amount, Long date,String kind,List<Allocation> allocations) {
        amount = amount.setScale(2);
        Accounts account=null;
        Transactions movement=null;
        if(accountId!=null) {
            account=accounts.findByIdOrThrow(accountId);
            if(!account.getUser().getId().equals(owner.getUser().getId()) || !Boolean.TRUE.equals(account.getEnabled()) || account.getType()==AccountType.CREDIT_CARD) fail("Escolha uma conta ativa sua para receber o valor.");
            entitlements.reconcileForMutation(owner.getUser());
            entitlements.requireAvailable(account);
        }
        if(amount.signum()>0) {
            if(account==null || date==null) fail("Informe a conta e a data do recebimento.");
            if(account.getType()==AccountType.SAVINGS) fail(com.cainanbt.softwares.controleja.utils.ConstsMessages.SAVINGS_ONLY_TRANSFER);
            Category category=owner.getType()==TransactionType.RECEITA?owner.getCategory():reimbursementCategory(owner.getUser());
            movement=Transactions.builder().id(UUID.randomUUID()).user(owner.getUser()).name("Recebimento · "+owner.getName())
                .description("").type(TransactionType.RECEITA).amount(amount).date(date).paid(true).fixed(false).enabled(true)
                .account(account).category(category).createdAt(DateUtils.getEpochNow()).itemReceiptOwnerId(owner.getId()).build();
            transactions.save(movement);
            account.credit(amount);
            accounts.update(account);
        }
        receipts.save(TransactionItemReceipt.builder().id(UUID.randomUUID()).owner(owner).user(owner.getUser()).requestId(requestId).itemId(itemId)
            .account(account).requestAccountId(accountId).accountName(account==null?null:account.getName())
            .movement(movement).amount(amount).date(date).kind(kind).allocations(allocations).createdAt(DateUtils.getEpochNow()).build());
    }

    public Category reimbursementCategory(Users user) {
        return categories.findByUserIdAndDeletedAtIsNull(user.getId()).stream()
            .filter(c->"RECEITA".equals(c.getCategoryType()) && "Reembolsos de despesas".equals(c.getName())).findFirst()
            .orElseGet(()->categories.save(Category.builder().id(UUID.randomUUID()).user(user).name("Reembolsos de despesas")
                .categoryType("RECEITA").enabled(true).isDefault(true).isSubCategory(false).createdAt(DateUtils.getEpochNow()).icon("payments").color("#22C9B5").build()));
    }

    public Transactions owner(UUID id) {
        Users user=SecurityContextUtils.getCurrentUser();
        invoices.lockPaymentsForUser(user.getId());
        UUID purchaseId=installments.findById(id).map(InstallmentPlan::getPurchaseId).orElse(id);
        Transactions tx=transactions.findById(purchaseId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        if(!tx.getUser().getId().equals(user.getId())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (!Boolean.TRUE.equals(tx.getEnabled())) fail("Este lançamento está inativo.");
        if(tx.getParentTransaction()!=null && TransactionComposition.supports(tx.getType())) tx=tx.getParentTransaction();
        if(!tx.getUser().getId().equals(user.getId())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return tx;
    }

    public boolean hasActive(Transactions tx) { return receipts.existsByOwnerIdAndReversedAtIsNullAndAmountGreaterThan(tx.getId(),BigDecimal.ZERO); }

    /** Guard all generic paths; dedicated reversal is the sole route for receipt movements. */
    public void guardMutation(UUID id, TransactionDTO dto, boolean deleting) {
        Transactions tx=owner(id);
        if(tx.getItemReceiptOwnerId()!=null) fail("Use o estorno do recebimento para alterar este movimento vinculado.");
        if(!Boolean.TRUE.equals(tx.getTrackItemReceipts())) return;
        if(deleting && hasActive(tx)) fail("Estorne os recebimentos antes de excluir este lançamento.");
        if(dto==null) return;
        if(tx.getType()==TransactionType.RECEITA && !Objects.equals(dto.getPaid(),tx.getPaid())) fail("Use a conclusão manual ou o estorno do controle de recebimentos.");
        if(hasActive(tx)) {
            Map<UUID,BigDecimal> allocated=allocationTotals(history(tx));
            BigDecimal requestedAmount = dto.getAmount();
            Transactions target=transactions.findById(id).orElse(null);
            InstallmentPlan targetInstallment=target==null?installments.findById(id).orElse(null):null;
            BigDecimal currentAmount = target!=null?target.getAmount():targetInstallment!=null?targetInstallment.getAmount():total(tx);
            TransactionAmounts currentAmounts=target!=null?target.getAmounts():targetInstallment==null?null:targetInstallment.getAmounts();
            boolean changedAdjustments = TransactionComposition.hasAmounts(dto)
                    && !sameAmounts(TransactionComposition.resolveAmounts(dto,currentAmounts,currentAmount),currentAmounts,currentAmount);
            if(dto.getType()!=tx.getType() || requestedAmount.compareTo(currentAmount)!=0 || changedAdjustments
                || (dto.getAccountId()!=null && !dto.getAccountId().equals(tx.getAccount().getId()))
                || (dto.getCreditCardId()!=null && (tx.getCreditCard()==null || !dto.getCreditCardId().equals(tx.getCreditCard().getId())))
                || (dto.getInstallments()!=null && dto.getInstallments() != (tx.getCreditCard()==null?series(tx).size():installments.findByPurchaseId(tx.getId()).size()))
                || Boolean.FALSE.equals(dto.getTrackItemReceipts()) || Boolean.TRUE.equals(dto.getIsFixed())!=Boolean.TRUE.equals(tx.getFixed()))
                fail("Estorne os recebimentos antes de alterar os valores ou a estrutura deste lançamento.");
            if(dto.getItems()!=null) {
                BigDecimal newDetailed = dto.getItems().stream().map(TransactionItemDTO::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
                if(tx.getType()==TransactionType.RECEITA && newDetailed.add(unassignedReceived(tx)).compareTo(total(tx))>0)
                    fail("Os novos itens conflitam com valores já recebidos sem item. Estorne esses recebimentos antes.");
                if(Boolean.TRUE.equals(tx.getItemReceiptsClosed()) && (newDetailed.compareTo(detailed(tx))!=0
                        || dto.getItems().size()!=items(tx).size())) fail("O controle concluído não permite alterar os valores detalhados.");
                for(TransactionItemDTO old:items(tx)) if(allocated.getOrDefault(old.id(),BigDecimal.ZERO).signum()>0) {
                    TransactionItemDTO next=dto.getItems().stream().filter(i->old.id().equals(i.id())).findFirst().orElseThrow(()->bad("Não remova itens com recebimentos."));
                    if(next.amount().compareTo(allocated.get(old.id()))<0) fail("O valor do item não pode ser menor que o recebido.");
                }
            }
        }
    }

    private List<Transactions> series(Transactions owner) {
        List<Transactions> result=new ArrayList<>(); result.add(owner);
        if(owner.getCreditCard()==null) result.addAll(transactions.findByParentTransactionId(owner.getId()));
        result.sort(Comparator.comparing(Transactions::getDate).thenComparing(Transactions::getCreatedAt));
        return result;
    }
    private boolean sameAmounts(TransactionAmounts requested,TransactionAmounts current,BigDecimal amount) {
        TransactionAmounts previous=current==null?new TransactionAmounts(amount,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO):current;
        return requested.originalAmount().compareTo(previous.originalAmount())==0
                && requested.interestAmount().compareTo(previous.interestAmount())==0
                && requested.fineAmount().compareTo(previous.fineAmount())==0
                && requested.surchargeAmount().compareTo(previous.surchargeAmount())==0
                && requested.discountAmount().compareTo(previous.discountAmount())==0;
    }
    private void refresh(Transactions owner) {
        BigDecimal amount=received(owner);
        List<Transactions> series=series(owner);
        for(Transactions tx:series) {
            BigDecimal applied=amount.min(tx.getAmount());
            tx.setItemReceiptsAppliedAmount(applied);
            amount=amount.subtract(applied);
        }
        transactions.saveAll(series);
    }
    private List<TransactionItemDTO> items(Transactions tx) { return tx.getItems()==null?List.of():tx.getItems(); }
    private BigDecimal detailed(Transactions tx) { return items(tx).stream().map(TransactionItemDTO::amount).reduce(BigDecimal.ZERO,BigDecimal::add); }
    private BigDecimal total(Transactions tx) { return series(tx).stream().map(Transactions::getAmount).reduce(BigDecimal.ZERO,BigDecimal::add); }
    private BigDecimal limit(Transactions tx) {
        BigDecimal base=tx.getItemsBaseAmount()!=null?tx.getItemsBaseAmount():series(tx).stream()
                .map(TransactionComposition::base).reduce(BigDecimal.ZERO,BigDecimal::add);
        return Boolean.TRUE.equals(tx.getTrackItemReceipts())?base.min(total(tx)):base;
    }
    private BigDecimal expected(Transactions tx) { return tx.getType()==TransactionType.RECEITA?total(tx):detailed(tx); }
    private List<TransactionItemReceipt> history(Transactions tx) { return receipts.findByOwnerIdOrderByCreatedAtAsc(tx.getId()); }
    private BigDecimal received(Transactions tx) { return history(tx).stream().filter(r->r.getReversedAt()==null).map(TransactionItemReceipt::getAmount).reduce(BigDecimal.ZERO,BigDecimal::add); }
    private BigDecimal receivedItem(Transactions tx,UUID id) {
        if(id==null) return BigDecimal.ZERO;
        return history(tx).stream().filter(r->r.getReversedAt()==null).flatMap(r->r.getAllocations().stream()).filter(a->id.equals(a.itemId())).map(Allocation::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
    }
    private BigDecimal unassignedReceived(Transactions tx) {
        List<TransactionItemReceipt> records=history(tx);
        return activeAmount(records).subtract(allocationTotals(records).values().stream().reduce(BigDecimal.ZERO,BigDecimal::add));
    }
    private BigDecimal activeAmount(List<TransactionItemReceipt> records) {
        return records.stream().filter(r->r.getReversedAt()==null).map(TransactionItemReceipt::getAmount).reduce(BigDecimal.ZERO,BigDecimal::add);
    }
    private Map<UUID,BigDecimal> allocationTotals(List<TransactionItemReceipt> records) {
        Map<UUID,BigDecimal> totals=new HashMap<>();
        records.stream().filter(r->r.getReversedAt()==null).flatMap(r->r.getAllocations().stream())
                .forEach(a->totals.merge(a.itemId(),a.amount(),BigDecimal::add));
        return totals;
    }
    private Map<String,Object> describe(Transactions tx) {
        List<TransactionItemReceipt> records=history(tx);
        Map<UUID,BigDecimal> allocated=allocationTotals(records);
        BigDecimal received=activeAmount(records), expected=expected(tx), detailed=detailed(tx);
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("ownerId",tx.getId()); out.put("enabled",Boolean.TRUE.equals(tx.getTrackItemReceipts())); out.put("closed",Boolean.TRUE.equals(tx.getItemReceiptsClosed()));
        out.put("type",tx.getType()); out.put("amount",total(tx)); out.put("detailLimit",limit(tx)); out.put("detailedAmount",detailed);
        out.put("undetailedAmount",limit(tx).subtract(detailed)); out.put("expectedAmount",expected); out.put("receivedAmount",received);
        out.put("outstandingAmount",expected.subtract(received)); out.put("netExpenseAmount",tx.getType()==TransactionType.DESPESA?total(tx).subtract(received):null);
        out.put("items",items(tx).stream().map(i->{
            BigDecimal paid=allocated.getOrDefault(i.id(),BigDecimal.ZERO); Map<String,Object> item=new LinkedHashMap<>();
            item.put("id",i.id());item.put("name",i.name());item.put("amount",i.amount());item.put("receivedAmount",paid);item.put("outstandingAmount",i.amount().subtract(paid));
            item.put("status",paid.signum()==0?"PENDING":paid.compareTo(i.amount())>=0?"RECEIVED":"PARTIAL");
            item.put("receiptInstallments",i.receiptInstallments());item.put("receiptFirstDue",i.receiptFirstDue());
            ReceiptSchedule next=ReceiptSchedule.next(i,paid);
            if(next!=null) { item.put("nextNumber",next.number());item.put("nextAmount",next.amount());item.put("nextDue",next.dueDate()); }
            return item;
        }).toList());
        out.put("receipts",records.stream().filter(r->r.getAmount().signum()>0).map(r->{
            Map<String,Object> row=new LinkedHashMap<>();row.put("id",r.getId());row.put("itemId",r.getItemId());row.put("requestId",r.getRequestId());
            row.put("accountId",r.getRequestAccountId());row.put("accountName",r.getAccount()==null?r.getAccountName():r.getAccount().getName());row.put("amount",r.getAmount());row.put("date",r.getDate());
            row.put("reversedAt",r.getReversedAt());row.put("movementId",r.getMovement()==null?null:r.getMovement().getId());return row;
        }).toList());
        return out;
    }
    /** Cobranças combinadas em parcelas que vencem até o fim do período. */
    public List<DashboardAlertDTO> planAlerts(UUID userId, long end) {
        List<DashboardAlertDTO> alerts=new ArrayList<>();
        for(Transactions tx:transactions.findOpenReceiptExpenses(userId)) {
            Map<UUID,BigDecimal> allocated=null;
            for(TransactionItemDTO item:items(tx)) {
                if(item.receiptInstallments()==null) continue;
                if(allocated==null) allocated=allocationTotals(history(tx));
                for(ReceiptSchedule next:ReceiptSchedule.dueUntil(item,allocated.getOrDefault(item.id(),BigDecimal.ZERO),end))
                    alerts.add(DashboardAlertDTO.builder().id(tx.getId())
                        .description(item.name()+" · "+next.number()+"/"+next.count()+" · "+tx.getName())
                        .amount(next.amount()).dueDate(next.dueDate()).type("REEMBOLSO").build());
            }
        }
        return alerts;
    }

    private void requireOpen(Transactions tx) {
        if(!Boolean.TRUE.equals(tx.getTrackItemReceipts())) fail("Ative o controle de recebimentos primeiro.");
        if(Boolean.TRUE.equals(tx.getItemReceiptsClosed())) fail("O controle já foi concluído.");
    }
    private static BadRequestException bad(String message) { return new BadRequestException(ConstsMessages.ERROR_TITLE,message); }
    private static void fail(String message) { throw bad(message); }
    private static void conflict() { throw new ResponseStatusException(HttpStatus.CONFLICT,"Este identificador já foi utilizado em outra operação."); }
}
