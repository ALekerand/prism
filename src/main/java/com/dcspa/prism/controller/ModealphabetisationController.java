package com.dcspa.prism.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.dcspa.prism.service.CentreAccessGuard;
import com.dcspa.prism.security.AuthUser;
import com.dcspa.prism.codegen.AutoCodePutMerge;

import com.dcspa.prism.controller.support.ReferentielEnricher;
import com.dcspa.prism.entity.Modealphabetisation;
import com.dcspa.prism.service.ModealphabetisationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/Modealphabetisations")
@RequiredArgsConstructor
public class ModealphabetisationController {

	private final ModealphabetisationService modealphabetisationService;
	private final CentreAccessGuard centreAccessGuard;

	@Transactional(readOnly = true)
	@GetMapping
	public ResponseEntity<List<Map<String, Object>>> findAll(@AuthenticationPrincipal AuthUser user) {
		return ResponseEntity.ok(centreAccessGuard.filterReadable(modealphabetisationService.findAll(), user).stream().map(this::toRow).toList());
	}

	@Transactional(readOnly = true)
	@GetMapping("/{id}")
	public ResponseEntity<Map<String, Object>> findById(@PathVariable Integer id, @AuthenticationPrincipal AuthUser user) {
		return centreAccessGuard.filterReadable(modealphabetisationService.findById(id), user)
				.map(this::toRow)
				.map(ResponseEntity::ok)
				.orElse(ResponseEntity.notFound().build());
	}

	@Transactional
	@PostMapping
	public ResponseEntity<Map<String, Object>> create(@RequestBody Modealphabetisation body, @AuthenticationPrincipal AuthUser user) {
		centreAccessGuard.requireWritable(body, user);
		return ResponseEntity.status(201).body(toRow(modealphabetisationService.save(body)));
	}

	@Transactional
	@PutMapping("/{id}")
	public ResponseEntity<Map<String, Object>> update(
			@PathVariable Integer id, @RequestBody Modealphabetisation body,
			@AuthenticationPrincipal AuthUser user) {
		centreAccessGuard.requireWritable(modealphabetisationService.findById(id).orElse(null), user);
		centreAccessGuard.requireWritable(body, user);
		Optional<Modealphabetisation> opt = modealphabetisationService.findById(id);
		if (opt.isEmpty()) {
			return ResponseEntity.notFound().build();
		}
		AutoCodePutMerge.preserveAutoCodeFromExisting(opt.get(), body);
		body.setId(id);
		return ResponseEntity.ok(toRow(modealphabetisationService.save(body)));
	}

	@DeleteMapping("/{id}")
	public ResponseEntity<Void> delete(@PathVariable Integer id, @AuthenticationPrincipal AuthUser user) {
		centreAccessGuard.requireWritable(modealphabetisationService.findById(id).orElse(null), user);
		modealphabetisationService.deleteById(id);
		return ResponseEntity.noContent().build();
	}

	private Map<String, Object> toRow(Modealphabetisation e) {
		return new LinkedHashMap<>(ReferentielEnricher.toRef(e));
	}
}
