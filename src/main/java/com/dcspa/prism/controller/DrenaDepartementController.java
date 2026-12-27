package com.dcspa.prism.controller;

import com.dcspa.prism.controller.support.ReferentielEnricher;
import com.dcspa.prism.entity.DrenaDepartement;
import com.dcspa.prism.service.DrenaDepartementService;
import com.dcspa.prism.service.GeoReferentielRules;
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
@RequestMapping("/api/drena-departement")
@RequiredArgsConstructor
public class DrenaDepartementController {

	private final DrenaDepartementService drenaDepartementService;
	private final GeoReferentielRules geoReferentielRules;

	@Transactional(readOnly = true)
	@GetMapping
	public ResponseEntity<List<Map<String, Object>>> findAll() {
		return ResponseEntity.ok(drenaDepartementService.findAll().stream().map(this::toRow).toList());
	}

	@Transactional(readOnly = true)
	@GetMapping("/{id}")
	public ResponseEntity<Map<String, Object>> findById(@PathVariable Integer id) {
		return drenaDepartementService.findById(id)
				.map(this::toRow)
				.map(ResponseEntity::ok)
				.orElse(ResponseEntity.notFound().build());
	}

	@Transactional
	@PostMapping
	public ResponseEntity<Map<String, Object>> create(@RequestBody DrenaDepartement body) {
		geoReferentielRules.assertRattachementUnique(null, body.getIdDrena() == null ? null : body.getIdDrena().getId(), body.getIdDepartement() == null ? null : body.getIdDepartement().getId());
		return ResponseEntity.status(201).body(toRow(drenaDepartementService.save(body)));
	}

	@Transactional
	@PutMapping("/{id}")
	public ResponseEntity<Map<String, Object>> update(@PathVariable Integer id, @RequestBody DrenaDepartement body) {
		Optional<DrenaDepartement> opt = drenaDepartementService.findById(id);
		if (opt.isEmpty()) {
			return ResponseEntity.notFound().build();
		}
		DrenaDepartement old = opt.get();
		Integer oldDrena = old.getIdDrena() == null ? null : old.getIdDrena().getId();
		Integer oldDep = old.getIdDepartement() == null ? null : old.getIdDepartement().getId();
		Integer newDrena = body.getIdDrena() == null ? null : body.getIdDrena().getId();
		Integer newDep = body.getIdDepartement() == null ? null : body.getIdDepartement().getId();
		if (!java.util.Objects.equals(oldDrena, newDrena) || !java.util.Objects.equals(oldDep, newDep)) {
			geoReferentielRules.assertRattachementRetirable(oldDrena, oldDep);
		}
		geoReferentielRules.assertRattachementUnique(id, newDrena, newDep);
		body.setId(id);
		return ResponseEntity.ok(toRow(drenaDepartementService.save(body)));
	}

	@DeleteMapping("/{id}")
	public ResponseEntity<Void> delete(@PathVariable Integer id) {
		drenaDepartementService.findById(id).ifPresent(dd -> geoReferentielRules.assertRattachementRetirable(dd.getIdDrena() == null ? null : dd.getIdDrena().getId(), dd.getIdDepartement() == null ? null : dd.getIdDepartement().getId()));
		drenaDepartementService.deleteById(id);
		return ResponseEntity.noContent().build();
	}

	private Map<String, Object> toRow(DrenaDepartement e) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("id", e.getId());
		ReferentielEnricher.putRef(m, "Drena", e.getIdDrena());
		ReferentielEnricher.putRef(m, "Departement", e.getIdDepartement());
		return m;
	}
}
