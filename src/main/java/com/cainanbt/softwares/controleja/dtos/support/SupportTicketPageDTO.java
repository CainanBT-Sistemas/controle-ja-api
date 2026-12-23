package com.cainanbt.softwares.controleja.dtos.support;

import java.util.List;

public record SupportTicketPageDTO(List<SupportTicketDTO> items, int page, int size, long totalItems,
                                   int totalPages) {
}
