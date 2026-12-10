package com.cainanbt.softwares.controleja.entities;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.math.BigDecimal;
import java.util.*;

@Entity @Table(name = "transaction_item_receipts")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class TransactionItemReceipt {
    @Id private UUID id;
    @ManyToOne @JoinColumn(name="owner_id",nullable=false) private Transactions owner;
    @ManyToOne @JoinColumn(name="user_id",nullable=false) private Users user;
    @Column(nullable=false) private UUID requestId;
    private UUID itemId;
    @ManyToOne @JoinColumn(name="account_id") private Accounts account;
    @ManyToOne @JoinColumn(name="movement_id") private Transactions movement;
    private UUID requestAccountId;
    private String accountName;
    @Column(nullable=false, precision=38,scale=2) private BigDecimal amount;
    private Long date;
    @Column(nullable=false) private String kind;
    @JdbcTypeCode(SqlTypes.JSON) private List<Allocation> allocations;
    @Column(nullable=false) private Long createdAt;
    private Long reversedAt;
    public record Allocation(UUID itemId, BigDecimal amount) {}
}
