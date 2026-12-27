package com.dcspa.prism.controller;

import com.dcspa.prism.codegen.AutoCodePutMerge;

import com.dcspa.prism.controller.support.ReferentielEnricher;
import com.dcspa.prism.entity.Commune;
import com.dcspa.prism.service.CommuneService;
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
@RequestMapping("/api/commune")
@RequiredArgsConstructor
public class CommuneController {

	private final com.dcspa.prism.service.GeoReferentielRules geoReferentielRules;
	private final CommuneService communeService;
	private final com.dcspa.prism.repository.SousPrefectureRepository sousPrefectureRepository;

	@Transactional(readOnly = true)
	@GetMapping
	public ResponseEntity<List<Map<String, Object>>> findAll() {
		return ResponseEntity.ok(communeService.findAll().stream().map(this::toRow).toList());
	}

	@Transactional(readOnly = true)
	@GetMapping("/{id}")
	public ResponseEntity<Map<String, Object>> findById(@PathVariable Integer id) {
		return communeService.findById(id)
				.map(this::toRow)
				.map(ResponseEntity::ok)
				.orElse(ResponseEntity.notFound().build());
	}

	@Transactional
	@PostMapping
	public ResponseEntity<Map<String, Object>> create(@RequestBody Commune body) {
		body.setNomCommune(geoReferentielRules.validateCommune(null, body.getNomCommune(), spId(body)));
		chargerSousPrefecture(body);
		return ResponseEntity.status(201).body(toRow(communeService.save(body)));
	}

	@Transactional
	@PutMapping("/{id}")
	public ResponseEntity<Map<String, Object>> update(@PathVariable Integer id, @RequestBody Commune body) {
		Optional<Commune> opt = communeService.findById(id);
		if (opt.isEmpty()) {
			return ResponseEntity.notFound().build();
		}
		body.setNomCommune(geoReferentielRules.validateCommune(id, body.getNomCommune(), spId(body)));
		chargerSousPrefecture(body);
		AutoCodePutMerge.preserveAutoCodeFromExisting(opt.get(), body);
		body.setId(id);
		return ResponseEntity.ok(toRow(communeService.save(body)));
	}

	@DeleteMapping("/{id}")
	public ResponseEntity<Void> delete(@PathVariable Integer id) {
		geoReferentielRules.assertCommuneSupprimable(id);
		communeService.deleteById(id);
		return ResponseEntity.noContent().build();
	}

	/** Remplace la référence {id} reçue par l'entité chargée (libellé renvoyé dans la réponse). */
	private void chargerSousPrefecture(Commune c) {
		c.setIdSousPrefecture(sousPrefectureRepository.findById(spId(c)).orElseThrow());
	}

	private static Integer spId(Commune c) {
		return c.getIdSousPrefecture() == null ? null : c.getIdSousPrefecture().getId();
	}

	private Map<String, Object> toRow(Commune e) {
		Map<String, Object> m = new LinkedHashMap<>(ReferentielEnricher.toRef(e));
		m.put("codeCommune", e.getCodeCommune());
		m.put("nomCommune", e.getNomCommune());
		ReferentielEnricher.putRef(m, "SousPrefecture", e.getIdSousPrefecture());
		return m;
	}
}
