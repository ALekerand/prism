package com.dcspa.prism.controller;

import com.dcspa.prism.codegen.AutoCodePutMerge;
import com.dcspa.prism.controller.support.ReferentielEnricher;
import com.dcspa.prism.entity.Region;
import com.dcspa.prism.service.RegionService;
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
@RequestMapping("/api/region")
@RequiredArgsConstructor
public class RegionController {

    private final com.dcspa.prism.service.GeoReferentielRules geoReferentielRules;
    private final RegionService regionService;

    @Transactional(readOnly = true)
    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> findAll() {
        return ResponseEntity.ok(regionService.findAll().stream().map(this::toRow).toList());
    }

    @Transactional(readOnly = true)
    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> findById(@PathVariable Integer id) {
        return regionService.findById(id)
                .map(this::toRow)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @Transactional
    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestBody Region body) {
        body.setLibelleRegion(geoReferentielRules.validateRegion(null, body.getLibelleRegion()));
        return ResponseEntity.status(201).body(toRow(regionService.save(body)));
    }

    @Transactional
    @PutMapping("/{id}")
    public ResponseEntity<Map<String, Object>> update(@PathVariable Integer id, @RequestBody Region body) {
        Optional<Region> opt = regionService.findById(id);
        if (opt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        AutoCodePutMerge.preserveAutoCodeFromExisting(opt.get(), body);
        body.setId(id);
        body.setLibelleRegion(geoReferentielRules.validateRegion(id, body.getLibelleRegion()));
        return ResponseEntity.ok(toRow(regionService.save(body)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Integer id) {
        if (regionService.findById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        geoReferentielRules.assertRegionSupprimable(id);
        regionService.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    private Map<String, Object> toRow(Region e) {
        return new LinkedHashMap<>(ReferentielEnricher.toRef(e));
    }
}
