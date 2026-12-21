package com.labslot.facility;

import java.util.List;

import com.labslot.common.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(FacilityController.class)
@Import(GlobalExceptionHandler.class)
class FacilityControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private FacilityService facilityService;

    @Test
    void getFacilitiesReturnsSeededList() throws Exception {
        when(facilityService.listFacilities()).thenReturn(List.of(
                new FacilityResponse(1L, "Systems Lab A-101", FacilityType.LAB, 40),
                new FacilityResponse(2L, "Quiet Study Room B-204", FacilityType.ROOM, 8)
        ));

        mockMvc.perform(get("/api/facilities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].name").value("Systems Lab A-101"))
                .andExpect(jsonPath("$[1].type").value("ROOM"));
    }
}
