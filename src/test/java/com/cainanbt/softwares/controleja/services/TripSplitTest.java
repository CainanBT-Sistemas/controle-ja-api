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

    @Test
    void peopleWithTheSameSharesDifferByAtMostOneCent() {
        assertAmounts("257.26", "128.63", "128.63");
        assertAmounts("277.75", "138.88", "138.87");
    }

    private static void assertAmounts(String total, String mine, String theirs) {
        List<TripDTO.Share> shares = TripService.split(new BigDecimal(total), List.of(
                new TripDTO.Participant("Você", 2, true, false),
                new TripDTO.Participant("Lucas", 2, false, false)));

        assertEquals(new BigDecimal(mine), shares.get(0).amount());
        assertEquals(new BigDecimal(theirs), shares.get(1).amount());
    }
}
