package com.labslot.facility;

public record FacilityResponse(
        Long id,
        String name,
        FacilityType type,
        Integer capacity
) {
    public static FacilityResponse from(Facility facility) {
        return new FacilityResponse(
                facility.getId(),
                facility.getName(),
                facility.getType(),
                facility.getCapacity()
        );
    }
}
