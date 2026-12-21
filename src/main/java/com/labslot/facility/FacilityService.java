package com.labslot.facility;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class FacilityService {

    private final FacilityRepository facilityRepository;

    public FacilityService(FacilityRepository facilityRepository) {
        this.facilityRepository = facilityRepository;
    }

    public List<FacilityResponse> listFacilities() {
        return facilityRepository.findAllByOrderByIdAsc().stream()
                .map(FacilityResponse::from)
                .toList();
    }

    public boolean existsById(Long id) {
        return facilityRepository.existsById(id);
    }
}
