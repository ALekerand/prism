package com.dcspa.prism.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CentreSupplementalFieldsGpsTest {

    @Test
    void accepteDegresDecimauxEtVirgule() {
        assertThat(CentreSupplementalFields.gps(" 5.3485 ", "latitude", 90)).isEqualTo("5.3485");
        assertThat(CentreSupplementalFields.gps("-4,0083", "longitude", 180)).isEqualTo("-4,0083");
        assertThat(CentreSupplementalFields.gps("  ", "latitude", 90)).isNull();
        assertThat(CentreSupplementalFields.gps(null, "latitude", 90)).isNull();
    }

    @Test
    void rejetteTexteEtHorsPlage() {
        assertThatThrownBy(() -> CentreSupplementalFields.gps("abc", "latitude", 90))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("nombre");
        assertThatThrownBy(() -> CentreSupplementalFields.gps("91", "latitude", 90))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("entre -90 et 90");
        assertThatThrownBy(() -> CentreSupplementalFields.gps("NaN", "longitude", 180))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
