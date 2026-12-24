package com.cainanbt.softwares.controleja.controller;

import com.cainanbt.softwares.controleja.dtos.salary.SalaryDTO;
import com.cainanbt.softwares.controleja.dtos.salary.SalaryReceiptDTO;
import com.cainanbt.softwares.controleja.dtos.salary.SalaryResponseDTO;
import com.cainanbt.softwares.controleja.services.salary.SalaryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("controle_ja_api/v1/salary")
@RequiredArgsConstructor
public class SalaryController {
    private final SalaryService service;

    @GetMapping
    public SalaryResponseDTO get() {
        return service.get();
    }

    @PostMapping("/preview")
    public SalaryResponseDTO.Preview preview(@Valid @RequestBody SalaryDTO dto) {
        return service.preview(dto);
    }

    @PutMapping
    public SalaryResponseDTO save(@Valid @RequestBody SalaryDTO dto) {
        return service.save(dto);
    }

    /** Lanca as receitas previstas que faltam. */
    @PostMapping("/sync")
    public SalaryResponseDTO sync() {
        return service.sync();
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete() {
        service.delete();
    }

    @PutMapping("/receipts/{month}/{part}")
    public SalaryResponseDTO confirm(@PathVariable String month, @PathVariable int part,
                                     @Valid @RequestBody SalaryReceiptDTO dto) {
        return service.confirm(month, part, dto.received());
    }
}
