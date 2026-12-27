package com.dcspa.prism.service;

import com.dcspa.prism.entity.NotificationLue;
import com.dcspa.prism.repository.NotificationLueRepository;
import com.dcspa.prism.security.AuthUser;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Suivi lu / non lu des alertes métier de la cloche, par utilisateur. */
@Service
@RequiredArgsConstructor
public class NotificationLueService {

	static final String KIND_RETURN = "return";
	static final String KIND_PENDING = "pending";
	private static final int MAX_KEY_LENGTH = 255;
	private static final int MAX_KEYS_PER_CALL = 100;

	private final NotificationLueRepository repository;

	/**
	 * Ajoute {@code notifKey} et {@code lu} à chaque item, et {@code nonLus} au bloc d'alertes.
	 * {@code dateField} : champ horodaté qui change quand l'alerte est « renouvelée » (nouveau retour, nouvelle soumission).
	 */
	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public void decorate(Map<String, Object> alertPayload, String kind, String dateField, AuthUser user) {
		Object rawItems = alertPayload.get("items");
		if (!(rawItems instanceof List<?> items) || items.isEmpty()) {
			alertPayload.put("nonLus", 0);
			return;
		}
		Integer userId = user == null ? null : user.getUserId();
		Set<String> keys = new LinkedHashSet<>();
		for (Object o : items) {
			Map<String, Object> item = (Map<String, Object>) o;
			String key = buildKey(kind, item, dateField);
			item.put("notifKey", key);
			keys.add(key);
		}
		Set<String> read = userId == null ? Set.of() : readKeys(userId, keys);
		int unread = 0;
		for (Object o : items) {
			Map<String, Object> item = (Map<String, Object>) o;
			boolean lu = read.contains((String) item.get("notifKey"));
			item.put("lu", lu);
			if (!lu) {
				unread++;
			}
		}
		alertPayload.put("nonLus", unread);
	}

	/** Volontairement non transactionnel : chaque insertion est isolée, un doublon concurrent est simplement ignoré. */
	public int markRead(AuthUser user, Collection<String> notifKeys) {
		if (user == null || user.getUserId() == null || notifKeys == null) {
			return 0;
		}
		Set<String> keys = new LinkedHashSet<>();
		for (String k : notifKeys) {
			if (k != null && !k.isBlank() && k.length() <= MAX_KEY_LENGTH && keys.size() < MAX_KEYS_PER_CALL) {
				keys.add(k.trim());
			}
		}
		if (keys.isEmpty()) {
			return 0;
		}
		Integer userId = user.getUserId();
		Set<String> already = readKeys(userId, keys);
		Instant now = Instant.now();
		int created = 0;
		for (String key : keys) {
			if (already.contains(key)) {
				continue;
			}
			NotificationLue row = new NotificationLue();
			row.setIdUser(userId);
			row.setNotifKey(key);
			row.setDateLecture(now);
			try {
				repository.saveAndFlush(row);
				created++;
			} catch (DataIntegrityViolationException ignored) {
				// Lue en parallèle (double clic, deux onglets) : déjà enregistrée.
			}
		}
		return created;
	}

	private Set<String> readKeys(Integer userId, Collection<String> keys) {
		Set<String> out = new HashSet<>();
		for (NotificationLue row : repository.findByIdUserAndNotifKeyIn(userId, keys)) {
			out.add(row.getNotifKey());
		}
		return out;
	}

	private static String buildKey(String kind, Map<String, Object> item, String dateField) {
		Object date = item.get(dateField);
		String stamp = date instanceof Instant instant ? String.valueOf(instant.toEpochMilli()) : "0";
		String key = kind + "|" + item.get("resourcePath") + "|" + item.get("recordId") + "|" + stamp;
		return key.length() > MAX_KEY_LENGTH ? key.substring(0, MAX_KEY_LENGTH) : key;
	}
}
