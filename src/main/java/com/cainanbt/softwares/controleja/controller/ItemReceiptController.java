package com.cainanbt.softwares.controleja.controller;
import com.cainanbt.softwares.controleja.dtos.ItemReceiptDTO;
import com.cainanbt.softwares.controleja.services.transactions.ItemReceiptService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController @RequiredArgsConstructor
@RequestMapping("controle_ja_api/v1/transactions/{id}/item-receipts")
public class ItemReceiptController {
    private final ItemReceiptService service;
    @GetMapping public Map<String,Object> get(@PathVariable UUID id) { return service.summary(id); }
    @PostMapping public Map<String,Object> receive(@PathVariable UUID id,@Valid @RequestBody ItemReceiptDTO dto) { return service.receive(id,dto); }
    @DeleteMapping("/{receiptId}") public Map<String,Object> reverse(@PathVariable UUID id,@PathVariable UUID receiptId) { return service.reverse(id,receiptId); }
    @PutMapping("/tracking") public Map<String,Object> tracking(@PathVariable UUID id,@Valid @RequestBody Tracking dto) { return service.tracking(id,dto.enabled()); }
    @PostMapping("/complete") public Map<String,Object> complete(@PathVariable UUID id,@Valid @RequestBody Completion dto) { return service.complete(id,dto); }
    public record Tracking(@NotNull Boolean enabled) {}
    public record Completion(@NotNull UUID requestId,UUID accountId,Long date) {}
}
