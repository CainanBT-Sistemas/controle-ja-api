package com.cainanbt.softwares.controleja.controller;

import com.cainanbt.softwares.controleja.dtos.TripDTO;
import com.cainanbt.softwares.controleja.services.TripService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/controle_ja_api/v1/trips")
@RequiredArgsConstructor
public class TripController {
    private final TripService service;

    @GetMapping
    public List<TripDTO.Response> list() {
        return service.list();
    }

    @GetMapping("/expenses")
    public List<TripDTO.Expense> candidates(@RequestParam long start, @RequestParam long end) {
        return service.candidates(start, end);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TripDTO.Response create(@Valid @RequestBody TripDTO dto) {
        return service.create(dto);
    }

    @PutMapping("/{id}")
    public TripDTO.Response update(@PathVariable UUID id, @Valid @RequestBody TripDTO dto) {
        return service.update(id, dto);
    }

    @PostMapping("/{id}/participants/{participantId}/receipts")
    public TripDTO.Response receive(@PathVariable UUID id, @PathVariable UUID participantId,
                                    @Valid @RequestBody TripDTO.Receipt dto) {
        return service.receive(id, participantId, dto);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
