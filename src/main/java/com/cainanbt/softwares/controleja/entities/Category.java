package com.cainanbt.softwares.controleja.entities;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "category", indexes = {
        @Index(name = "idx_category_user_deleted_type", columnList = "user_id, deletedAt, categoryType"),
        @Index(name = "idx_category_parent_deleted", columnList = "sub_category_id, deletedAt"),
        @Index(name = "idx_category_user_name_deleted", columnList = "user_id, name, deletedAt")
})
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
@DynamicUpdate
@Setter
@ToString
@SQLDelete(sql = "UPDATE category SET deleted_at = EXTRACT(EPOCH FROM NOW()) * 1000 WHERE id = ?")
// Sem @SQLRestriction: quem referencia um registro excluído precisa continuar carregando-o.
// Consultas de registros ativos filtram deletedAt explicitamente.
public class Category {
    @Id
    private UUID id;
    @Column(nullable = false)
    private String name;
    @Column(nullable = false)
    private String categoryType;
    @Column(nullable = false)
    private Boolean enabled;
    @Builder.Default
    @ColumnDefault("false")
    @Column(name = "plan_restricted", nullable = false)
    private Boolean planRestricted = false;
    @Column(nullable = false)
    private Boolean isSubCategory;
    @Column(nullable = false)
    private Long createdAt;
    @Column(nullable = true)
    private String icon;
    @Column(nullable = true)
    private String color;

    @Builder.Default
    @Column(name = "is_default", columnDefinition = "boolean default false not null")
    private Boolean isDefault = false;

    @Column(nullable = true)
    private Long updatedAt;
    @Column(nullable = true)
    private Long deletedAt;
    @ManyToOne
    @JoinColumn(name = "user_id",nullable = false)
    private Users user;
    @Builder.Default
    @OneToMany(mappedBy = "subCategory", cascade = CascadeType.ALL, orphanRemoval = true)
    @SQLRestriction("deleted_at IS NULL")
    private List<Category> subCategories = new ArrayList<>();
    @ManyToOne
    @JoinColumn(name = "sub_category_id")
    private Category subCategory;

}
