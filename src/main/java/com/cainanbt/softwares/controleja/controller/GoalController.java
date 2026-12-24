package com.cainanbt.softwares.controleja.controller;

import org.springframework.http.ResponseEntity;
import com.cainanbt.softwares.controleja.services.ItemOrderService;
import com.cainanbt.softwares.controleja.services.salary.SalaryService;
import com.cainanbt.softwares.controleja.dtos.ItemOrderDTO;
import com.cainanbt.softwares.controleja.dtos.goals.GoalDTO;
import com.cainanbt.softwares.controleja.dtos.goals.GoalResponseDTO;
import com.cainanbt.softwares.controleja.dtos.goals.GoalSettingsDTO;
import com.cainanbt.softwares.controleja.dtos.goals.GoalSettingsResponseDTO;
import com.cainanbt.softwares.controleja.services.goals.GoalService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/controle_ja_api/v1/goals")
@RequiredArgsConstructor
public class GoalController {
    private final GoalService service;
    private final ItemOrderService itemOrderService;
    private final SalaryService salaryService;

    @GetMapping
    public List<GoalResponseDTO> list(@RequestParam(required = false) String month) {
        return service.list(month);
    }

    @PostMapping
    public GoalResponseDTO create(@Valid @RequestBody GoalDTO dto) {
        return service.create(dto);
    }

    @PutMapping("/order")
    public ResponseEntity<Void> order(@RequestBody @Valid ItemOrderDTO dto) {
        itemOrderService.orderGoals(dto.ids());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}")
    public GoalResponseDTO update(@PathVariable UUID id, @Valid @RequestBody GoalDTO dto) {
        return service.update(id, dto);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }

    @GetMapping("/settings")
    public GoalSettingsResponseDTO settings() {
        return service.settings();
    }

    @PutMapping("/settings")
    public GoalSettingsResponseDTO updateSettings(@Valid @RequestBody GoalSettingsDTO dto) {
        return service.updateSettings(dto);
    }

    @DeleteMapping("/settings/salary")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeSalary() {
        // Apaga tambem o cadastro, os descontos e o historico.
        salaryService.delete();
    }
}
