package com.dcspa.prism.repository;

import com.dcspa.prism.entity.NotificationLue;
import com.dcspa.prism.repositorybase.BaseRepository;
import java.util.Collection;
import java.util.List;

public interface NotificationLueRepository extends BaseRepository<NotificationLue, Integer> {
	List<NotificationLue> findByIdUserAndNotifKeyIn(Integer idUser, Collection<String> notifKeys);
}
