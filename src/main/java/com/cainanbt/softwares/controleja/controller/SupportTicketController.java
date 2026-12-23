package com.cainanbt.softwares.controleja.controller;

import com.cainanbt.softwares.controleja.dtos.support.CreateSupportTicketDTO;
import com.cainanbt.softwares.controleja.dtos.support.SupportTicketDTO;
import com.cainanbt.softwares.controleja.services.support.SupportTicketService;
import com.cainanbt.softwares.controleja.utils.SecurityContextUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/controle_ja_api/v1/support/tickets")
public class SupportTicketController {
    private final SupportTicketService service;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SupportTicketDTO create(@Valid @RequestBody CreateSupportTicketDTO request) {
        return service.create(SecurityContextUtils.getCurrentUser().getId(), request);
    }

    @GetMapping
    public List<SupportTicketDTO> list() {
        return service.listOwn(SecurityContextUtils.getCurrentUser().getId());
    }

    @PostMapping(value = "/{id}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void attach(@PathVariable UUID id, @RequestPart("images") List<MultipartFile> images) {
        service.attach(SecurityContextUtils.getCurrentUser().getId(), id,
                images.stream().map(SupportTicketController::bytes).toList());
    }

    private static byte[] bytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
