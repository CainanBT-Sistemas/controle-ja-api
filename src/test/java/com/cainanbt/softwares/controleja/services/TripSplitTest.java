package com.cainanbt.softwares.controleja.services;

import com.cainanbt.softwares.controleja.dtos.TripDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TripSplitTest {
    @Test
    void coupleCountsTwiceAndLeftoverCentsStayWithTheUser() {
        List<TripDTO.Share> shares = TripService.split(new BigDecimal("100.00"), List.of(
                new TripDTO.Participant("Você", 1, true, false),
                new TripDTO.Participant("Casal", 2, false, false)));

        assertEquals(new BigDecimal("33.34"), shares.get(0).amount());
        assertEquals(new BigDecimal("66.66"), shares.get(1).amount());
    }
}
