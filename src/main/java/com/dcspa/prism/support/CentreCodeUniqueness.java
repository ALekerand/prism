package com.dcspa.prism.support;

import com.dcspa.prism.repository.CentreRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Le code centre identifie un centre tous types confondus (alpha, CEC, CP, SIE) : toutes les données existantes
 * respectent cette unicité, que la base n'impose pas. Contrôlé à la création (le code n'est plus modifiable ensuite).
 */
public final class CentreCodeUniqueness {

    private CentreCodeUniqueness() {
    }

    /** @throws ResponseStatusException 409 si un centre porte déjà ce code (comparaison sans espaces autour). */
    public static String requireAvailable(CentreRepository centreRepository, String codeCentre) {
        if (codeCentre == null || codeCentre.isBlank()) {
            return codeCentre;
        }
        String code = codeCentre.trim();
        if (centreRepository.existsByCodeCentre(code)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Le code centre « " + code + " » est déjà utilisé par un autre centre.");
        }
        return code;
    }
}
