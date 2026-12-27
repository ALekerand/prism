package com.dcspa.prism.support;

import com.dcspa.prism.repository.CentreRepository;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CentreCodeUniquenessTest {

    @Test
    void codeLibreRetourneSansEspaces() {
        CentreRepository repo = mock(CentreRepository.class);
        when(repo.existsByCodeCentre("C-01")).thenReturn(false);
        assertThat(CentreCodeUniqueness.requireAvailable(repo, " C-01 ")).isEqualTo("C-01");
    }

    @Test
    void codeDejaPrisDonne409() {
        CentreRepository repo = mock(CentreRepository.class);
        when(repo.existsByCodeCentre("C-01")).thenReturn(true);
        assertThatThrownBy(() -> CentreCodeUniqueness.requireAvailable(repo, "C-01"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("déjà utilisé");
    }
}
