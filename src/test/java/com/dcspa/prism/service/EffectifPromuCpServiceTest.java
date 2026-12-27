package com.dcspa.prism.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dcspa.prism.entity.Cp;
import com.dcspa.prism.entity.EffectifPromuCp;
import com.dcspa.prism.repository.CpRepository;
import com.dcspa.prism.repository.EffectifPromuCpRepository;
import com.dcspa.prism.security.AuthUser;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Le drapeau cp.EST_PROMU suit l'existence des lignes d'effectif promu ; le centre doit être dans le périmètre. */
class EffectifPromuCpServiceTest {

	private EffectifPromuCpRepository repo;
	private CpRepository cpRepo;
	private CentreAccessGuard guard;
	private EffectifPromuCpService service;
	private final AuthUser user = mock(AuthUser.class);

	@BeforeEach
	void setUp() {
		repo = mock(EffectifPromuCpRepository.class);
		cpRepo = mock(CpRepository.class);
		guard = mock(CentreAccessGuard.class);
		service = new EffectifPromuCpService(repo, cpRepo, guard);
		when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
	}

	private static Cp cp(int id, Boolean promu) {
		Cp c = new Cp();
		c.setId(id);
		c.setEstPromu(promu);
		return c;
	}

	private static EffectifPromuCp ligne(Integer id, int centre) {
		EffectifPromuCp e = new EffectifPromuCp();
		e.setId(id);
		e.setIdCentre(cp(centre, null));
		return e;
	}

	@Test
	void creationPromeutLeCentre() {
		Cp centre = cp(10, false);
		when(cpRepo.findById(10)).thenReturn(Optional.of(centre));
		when(repo.existsByIdCentre_Id(10)).thenReturn(true);
		service.save(ligne(null, 10), user);
		verify(guard).requireWritable(10, user);
		assertThat(centre.getEstPromu()).isTrue();
	}

	@Test
	void centreHorsPerimetreRefuseSansEcriture() {
		doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(guard).requireWritable(eq(10), any());
		assertThatThrownBy(() -> service.save(ligne(null, 10), user)).isInstanceOf(ResponseStatusException.class);
		verify(repo, never()).save(any());
	}

	@Test
	void suppressionDeLaDerniereLigneRetireLaPromotion() {
		Cp centre = cp(10, true);
		when(repo.findById(5)).thenReturn(Optional.of(ligne(5, 10)));
		when(cpRepo.findById(10)).thenReturn(Optional.of(centre));
		when(repo.existsByIdCentre_Id(10)).thenReturn(false);
		service.deleteById(5, user);
		verify(repo).deleteById(5);
		assertThat(centre.getEstPromu()).isFalse();
	}

	@Test
	void suppressionAvecAutresLignesGardeLaPromotion() {
		Cp centre = cp(10, true);
		when(repo.findById(5)).thenReturn(Optional.of(ligne(5, 10)));
		when(cpRepo.findById(10)).thenReturn(Optional.of(centre));
		when(repo.existsByIdCentre_Id(10)).thenReturn(true);
		service.deleteById(5, user);
		assertThat(centre.getEstPromu()).isTrue();
		verify(cpRepo, never()).save(any());
	}

	@Test
	void changementDeCentreRecalculeLesDeux() {
		Cp ancien = cp(10, true);
		Cp nouveau = cp(11, false);
		when(repo.findById(5)).thenReturn(Optional.of(ligne(5, 10)));
		when(cpRepo.findById(10)).thenReturn(Optional.of(ancien));
		when(cpRepo.findById(11)).thenReturn(Optional.of(nouveau));
		when(repo.existsByIdCentre_Id(10)).thenReturn(false);
		when(repo.existsByIdCentre_Id(11)).thenReturn(true);
		service.save(ligne(5, 11), user);
		verify(guard).requireWritable(10, user);
		verify(guard).requireWritable(11, user);
		assertThat(ancien.getEstPromu()).isFalse();
		assertThat(nouveau.getEstPromu()).isTrue();
	}
}
