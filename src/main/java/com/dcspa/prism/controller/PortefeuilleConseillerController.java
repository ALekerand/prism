package com.dcspa.prism.controller;

import com.dcspa.prism.controller.support.PermissionGuard;
import com.dcspa.prism.dto.PortefeuilleTransfertRequest;
import com.dcspa.prism.security.AuthUser;
import com.dcspa.prism.service.PortefeuilleConseillerService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Portefeuilles conseillers : attribution des centres non attribués et transfert entre conseillers (remplacement).
 * Permission {@code ADMIN_PORTEFEUILLES} (LIRE / MODIFIER), attribuable à tout rôle par l'administrateur.
 */
@RestController
@RequestMapping("/api/portefeuilles")
@RequiredArgsConstructor
public class PortefeuilleConseillerController {

	private static final String FEATURE = PortefeuilleConseillerService.FEATURE;

	private final PortefeuilleConseillerService service;

	@GetMapping("/ieps")
	public ResponseEntity<?> ieps(@RequestParam(required = false) String q, @AuthenticationPrincipal AuthUser user) {
		ResponseEntity<?> denied = PermissionGuard.require(user, FEATURE, "LIRE");
		return denied != null ? denied : ResponseEntity.ok(service.ieps(q, user));
	}

	@GetMapping("/journal")
	public ResponseEntity<?> journal(
			@RequestParam(required = false) Integer idIep,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "10") int size,
			@AuthenticationPrincipal AuthUser user) {
		ResponseEntity<?> denied = PermissionGuard.require(user, FEATURE, "LIRE");
		return denied != null ? denied : ResponseEntity.ok(service.journal(idIep, page, size, user));
	}

	@GetMapping("/{idIep}")
	public ResponseEntity<?> overview(@PathVariable Integer idIep, @AuthenticationPrincipal AuthUser user) {
		ResponseEntity<?> denied = PermissionGuard.require(user, FEATURE, "LIRE");
		return denied != null ? denied : ResponseEntity.ok(service.overview(idIep, user));
	}

	@GetMapping("/{idIep}/centres")
	public ResponseEntity<?> centres(
			@PathVariable Integer idIep,
			@RequestParam(required = false) String source,
			@RequestParam(required = false) String q,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "50") int size,
			@AuthenticationPrincipal AuthUser user) {
		ResponseEntity<?> denied = PermissionGuard.require(user, FEATURE, "LIRE");
		return denied != null ? denied : ResponseEntity.ok(service.centres(idIep, source, q, page, size, user));
	}

	@PostMapping("/apercu")
	public ResponseEntity<?> preview(
			@RequestBody PortefeuilleTransfertRequest request, @AuthenticationPrincipal AuthUser user) {
		ResponseEntity<?> denied = PermissionGuard.require(user, FEATURE, "MODIFIER");
		return denied != null ? denied : ResponseEntity.ok(service.preview(request, user));
	}

	@PostMapping("/transfert")
	public ResponseEntity<?> transfer(
			@RequestBody PortefeuilleTransfertRequest request, @AuthenticationPrincipal AuthUser user) {
		ResponseEntity<?> denied = PermissionGuard.require(user, FEATURE, "MODIFIER");
		return denied != null ? denied : ResponseEntity.ok(service.transfer(request, user));
	}
}
