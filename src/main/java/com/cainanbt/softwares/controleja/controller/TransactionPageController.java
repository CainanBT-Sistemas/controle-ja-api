package com.cainanbt.softwares.controleja.controller;

import com.cainanbt.softwares.controleja.dtos.responses.TransactionPageResponse;
import com.cainanbt.softwares.controleja.dtos.responses.TransactionResponseDTO;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import com.cainanbt.softwares.controleja.services.impl.TransactionPageService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("controle_ja_api/v1/transactions")
public class TransactionPageController {
    private final TransactionPageService service;

    public TransactionPageController(TransactionPageService service) {
        this.service = service;
    }

    @GetMapping("/page")
    public TransactionPageResponse page(
            @RequestParam long start,
            @RequestParam long end,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) List<UUID> categoryIds,
            @RequestParam(required = false) List<UUID> accountIds) {
        return service.page(start, end, limit, cursor, q, type, categoryIds, accountIds);
    }

    @GetMapping("/{id}/counterpart")
    public TransactionResponseDTO counterpart(@PathVariable UUID id) {
        return service.counterpart(id);
    }
}
