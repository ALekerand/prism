package com.dcspa.prism.config;

import com.dcspa.prism.entity.AppRole;
import com.dcspa.prism.entity.Fonctionnalite;
import com.dcspa.prism.entity.Permission;
import com.dcspa.prism.entity.RoleFonctionnalitePermission;
import com.dcspa.prism.repository.AppRoleRepository;
import com.dcspa.prism.repository.FonctionnaliteRepository;
import com.dcspa.prism.repository.PermissionRepository;
import com.dcspa.prism.repository.RoleFonctionnalitePermissionRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Droits menu « Centres », « Personnel » et « Promoteurs » pour les rôles opérationnels terrain, avec les codes
 * du catalogue menu ({@link MenuRbacInitializer}) : CENTRES_ALPHA / CEC / CP / SIE, CENTRES_CP_PROMUS, PERSONNEL,
 * PROMOTEUR.
 * <ul>
 *   <li>Conseiller : enregistre ses centres et leur personnel (lire, créer, modifier) ; consulte les promoteurs.</li>
 *   <li>Coordonnateur, superviseur, IEPP, superviseur AENF, directeur : consultation.</li>
 * </ul>
 * Ajoute les droits manquants seulement (n'en retire aucun) ; un rôle absent de la base est ignoré.
 */
@Component
@RequiredArgsConstructor
public class CentresRbacInitializer {

	static final List<String> CENTRE_MENU_CODES = List.of(
			"CENTRES_ALPHA", "CENTRES_CEC", "CENTRES_CP", "CENTRES_SIE", MenuRbacInitializer.CENTRES_CP_PROMUS);
	static final String PERSONNEL = "PERSONNEL";
	static final String PROMOTEUR = "PROMOTEUR";
	static final List<String> READ_ONLY_ROLES = List.of("COORDONNATEUR", "SUPERVISEUR", "IEPP", "SUPERVISEUR_AENF", "DIRECTEUR");

	private final AppRoleRepository appRoleRepository;
	private final FonctionnaliteRepository fonctionnaliteRepository;
	private final PermissionRepository permissionRepository;
	private final RoleFonctionnalitePermissionRepository roleFonctionnalitePermissionRepository;

	@EventListener(ApplicationReadyEvent.class)
	@Order(36)
	@Transactional
	public void initCentresMenuPermissions() {
		Permission lire = requirePermission("LIRE");
		Permission creer = requirePermission("CREER");
		Permission modifier = requirePermission("MODIFIER");

		List<Fonctionnalite> centres = CENTRE_MENU_CODES.stream().map(this::requireFonctionnalite).toList();
		Fonctionnalite personnel = requireFonctionnalite(PERSONNEL);
		Fonctionnalite promoteur = requireFonctionnalite(PROMOTEUR);

		appRoleRepository.findByCodeRole("CONSEILLER").ifPresent(conseiller -> {
			for (Fonctionnalite fn : centres) {
				grant(conseiller, fn, lire, creer, modifier);
			}
			grant(conseiller, personnel, lire, creer, modifier);
			grant(conseiller, promoteur, lire);
		});

		for (String roleCode : READ_ONLY_ROLES) {
			appRoleRepository.findByCodeRole(roleCode).ifPresent(role -> {
				for (Fonctionnalite fn : centres) {
					grant(role, fn, lire);
				}
				grant(role, personnel, lire);
				grant(role, promoteur, lire);
			});
		}
	}

	private Permission requirePermission(String code) {
		return permissionRepository.findByCodePermission(code)
				.orElseThrow(() -> new IllegalStateException("Permission introuvable: " + code));
	}

	private Fonctionnalite requireFonctionnalite(String code) {
		return fonctionnaliteRepository.findByCodeFonctionnalite(code)
				.orElseThrow(() -> new IllegalStateException("Fonctionnalité introuvable: " + code));
	}

	private void grant(AppRole role, Fonctionnalite fonctionnalite, Permission... permissions) {
		for (Permission permission : permissions) {
			if (roleFonctionnalitePermissionRepository.existsByRole_IdAndFonctionnalite_IdAndPermission_Id(
					role.getId(), fonctionnalite.getId(), permission.getId())) {
				continue;
			}
			RoleFonctionnalitePermission rfp = new RoleFonctionnalitePermission();
			rfp.setRole(role);
			rfp.setFonctionnalite(fonctionnalite);
			rfp.setPermission(permission);
			roleFonctionnalitePermissionRepository.save(rfp);
		}
	}
}
