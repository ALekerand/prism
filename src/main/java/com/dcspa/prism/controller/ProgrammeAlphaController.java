package com.dcspa.prism.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.dcspa.prism.service.CentreAccessGuard;
import com.dcspa.prism.security.AuthUser;
import com.dcspa.prism.controller.support.ReferentielEnricher;
import com.dcspa.prism.entity.ProgrammeAlpha;
import com.dcspa.prism.service.ProgrammeAlphaService;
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
@RequestMapping("/api/programme-alpha")
@RequiredArgsConstructor
public class ProgrammeAlphaController {

	private final ProgrammeAlphaService programmeAlphaService;
	private final CentreAccessGuard centreAccessGuard;

	@Transactional(readOnly = true)
	@GetMapping
	public ResponseEntity<List<Map<String, Object>>> findAll(@AuthenticationPrincipal AuthUser user) {
		return ResponseEntity.ok(centreAccessGuard.filterReadable(programmeAlphaService.findAll(), user).stream().map(this::toRow).toList());
	}

	@Transactional(readOnly = true)
	@GetMapping("/{id}")
	public ResponseEntity<Map<String, Object>> findById(@PathVariable Integer id, @AuthenticationPrincipal AuthUser user) {
		return centreAccessGuard.filterReadable(programmeAlphaService.findById(id), user)
				.map(this::toRow)
				.map(ResponseEntity::ok)
				.orElse(ResponseEntity.notFound().build());
	}

	@Transactional
	@PostMapping
	public ResponseEntity<Map<String, Object>> create(@RequestBody ProgrammeAlpha body, @AuthenticationPrincipal AuthUser user) {
		centreAccessGuard.requireWritable(body, user);
		return ResponseEntity.status(201).body(toRow(programmeAlphaService.save(body)));
	}

	@Transactional
	@PutMapping("/{id}")
	public ResponseEntity<Map<String, Object>> update(@PathVariable Integer id, @RequestBody ProgrammeAlpha body,
			@AuthenticationPrincipal AuthUser user) {
		centreAccessGuard.requireWritable(programmeAlphaService.findById(id).orElse(null), user);
		centreAccessGuard.requireWritable(body, user);
		Optional<ProgrammeAlpha> opt = programmeAlphaService.findById(id);
		if (opt.isEmpty()) {
			return ResponseEntity.notFound().build();
		}
		body.setId(id);
		return ResponseEntity.ok(toRow(programmeAlphaService.save(body)));
	}

	@DeleteMapping("/{id}")
	public ResponseEntity<Void> delete(@PathVariable Integer id, @AuthenticationPrincipal AuthUser user) {
		centreAccessGuard.requireWritable(programmeAlphaService.findById(id).orElse(null), user);
		programmeAlphaService.deleteById(id);
		return ResponseEntity.noContent().build();
	}

	private Map<String, Object> toRow(ProgrammeAlpha e) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("id", e.getId());
		ReferentielEnricher.putRef(m, "Programme", e.getIdProgramme());
		ReferentielEnricher.putRef(m, "Alpha", e.getIdCentre());
		return m;
	}
}
