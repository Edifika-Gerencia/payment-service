package com.edifika.payment.shared.security;

import com.edifika.payment.shared.client.ResidentialClient;
import com.edifika.payment.shared.exception.BusinessException;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.stream.Collectors;

/** Reglas de acceso: el admin ve todo; el residente solo sus departamentos / edificios. */
@Component
public class Access {

    private final ResidentialClient residential;

    public Access(ResidentialClient residential) {
        this.residential = residential;
    }

    /** Administrador: departamentos de SUS edificios. Residente: donde vive. */
    public Set<Long> myUnitIds() {
        if (!CurrentUser.isAdmin()) return residential.myUnits().stream().map(ResidentialClient.UserUnit::idUnit).collect(Collectors.toSet());
        var paid = myBuildingIds();
        return residential.allUnits().stream().filter(u -> paid.contains(u.idBuilding())).map(ResidentialClient.Unit::idUnit).collect(Collectors.toSet());
    }

    public Set<Long> myBuildingIds() {
        if (CurrentUser.isAdmin()) return residential.myBuildings().stream().filter(ResidentialClient.Building::premium)
                .map(ResidentialClient.Building::idBuilding).collect(Collectors.toSet());
        return residential.myUnits().stream().map(ResidentialClient.UserUnit::idBuilding).collect(Collectors.toSet());
    }

    /** El administrador ve su edificio; el propietario (OWNER) el edificio donde tiene departamento. */
    public void assertOwnedBuilding(Long buildingId) {
        if (CurrentUser.isAdmin()) { assertAnyBuilding(buildingId); return; }
        boolean owner = residential.myUnits().stream()
                .anyMatch(u -> "OWNER".equals(u.relationType()) && u.idBuilding().equals(buildingId));
        if (!owner) throw BusinessException.forbidden("Solo el propietario de un departamento del edificio puede ver esta informacion");
    }

    /** Para lo incluido en el plan Gratis (gastos y resumen): cualquier edificio propio, pagado o no. */
    public Set<Long> anyBuildingIds() {
        if (!CurrentUser.isAdmin()) return myBuildingIds();
        return residential.myBuildings().stream().map(ResidentialClient.Building::idBuilding).collect(Collectors.toSet());
    }

    public void assertAnyBuilding(Long buildingId) {
        if (!anyBuildingIds().contains(buildingId)) throw BusinessException.forbidden("No tienes acceso a este edificio");
    }

    public void assertUnit(Long unitId) {
        if (!myUnitIds().contains(unitId)) throw BusinessException.forbidden("No tienes acceso a este departamento");
    }

    public void assertBuilding(Long buildingId) {
        if (!myBuildingIds().contains(buildingId)) throw BusinessException.forbidden("No tienes acceso a este edificio");
    }
}
