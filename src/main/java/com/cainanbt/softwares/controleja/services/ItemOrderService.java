package com.cainanbt.softwares.controleja.services;

import com.cainanbt.softwares.controleja.entities.Accounts;
import com.cainanbt.softwares.controleja.entities.CreditCard;
import com.cainanbt.softwares.controleja.entities.Goal;
import com.cainanbt.softwares.controleja.exceptions.models.BadRequestException;
import com.cainanbt.softwares.controleja.repositories.AccountsRepository;
import com.cainanbt.softwares.controleja.repositories.CreditCardRepository;
import com.cainanbt.softwares.controleja.repositories.GoalRepository;
import com.cainanbt.softwares.controleja.utils.SecurityContextUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Grava a ordem em que o usuário quer ver contas, cartões e metas. */
@Service
@RequiredArgsConstructor
@Transactional
public class ItemOrderService {
    private final AccountsRepository accountsRepository;
    private final CreditCardRepository creditCardRepository;
    private final GoalRepository goalRepository;

    public void orderAccounts(List<UUID> ids) {
        apply(ids, accountsRepository.findByUserId(currentUserId()), Accounts::getId, Accounts::setSortOrder);
    }

    public void orderCards(List<UUID> ids) {
        apply(ids, creditCardRepository.findByUserId(currentUserId()), CreditCard::getId, CreditCard::setSortOrder);
    }

    public void orderGoals(List<UUID> ids) {
        apply(ids, goalRepository.findAllByUser(currentUserId()), Goal::getId, Goal::setSortOrder);
    }

    /** Só aceita itens do próprio usuário; os que ficarem de fora voltam para o fim da lista. */
    private static <T> void apply(List<UUID> ids, List<T> owned, Function<T, UUID> idOf,
                                  BiConsumer<T, Integer> setOrder) {
        Map<UUID, T> byId = owned.stream().collect(Collectors.toMap(idOf, Function.identity()));
        if (new HashSet<>(ids).size() != ids.size() || !byId.keySet().containsAll(ids)) {
            throw new BadRequestException("Erro", "A lista mudou. Atualize a tela e tente de novo.");
        }
        owned.forEach(item -> setOrder.accept(item, null));
        for (int i = 0; i < ids.size(); i++) {
            setOrder.accept(byId.get(ids.get(i)), i);
        }
    }

    private static UUID currentUserId() {
        return SecurityContextUtils.getCurrentUser().getId();
    }
}
