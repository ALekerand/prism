package com.dcspa.prism.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Alerte métier (cloche) déjà consultée par un utilisateur. */
@Getter
@Setter
@Entity
@Table(
		name = "notification_lue",
		uniqueConstraints = @UniqueConstraint(name = "UK_NOTIFICATION_LUE_USER_KEY", columnNames = { "ID_USER", "NOTIF_KEY" }))
public class NotificationLue {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "ID_NOTIFICATION_LUE", nullable = false)
	private Integer id;

	@Column(name = "ID_USER", nullable = false)
	private Integer idUser;

	@Column(name = "NOTIF_KEY", nullable = false, length = 255)
	private String notifKey;

	@Column(name = "DATE_LECTURE", nullable = false)
	private Instant dateLecture;
}
