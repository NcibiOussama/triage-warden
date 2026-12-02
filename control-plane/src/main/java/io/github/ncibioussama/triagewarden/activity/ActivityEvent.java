package io.github.ncibioussama.triagewarden.activity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "activity_event")
class ActivityEvent {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "scan_id")
	private UUID scanId;

	@Column(name = "finding_id")
	private UUID findingId;

	private Instant at;

	@Enumerated(EnumType.STRING)
	private ActivityLog.Level level;

	private String code;

	private String params;

	protected ActivityEvent() {
	}

	ActivityEvent(UUID scanId, UUID findingId, Instant at, ActivityLog.Level level, String code, String params) {
		this.scanId = scanId;
		this.findingId = findingId;
		this.at = at;
		this.level = level;
		this.code = code;
		this.params = params;
	}

	Long getId() {
		return id;
	}

	UUID getFindingId() {
		return findingId;
	}

	Instant getAt() {
		return at;
	}

	ActivityLog.Level getLevel() {
		return level;
	}

	String getCode() {
		return code;
	}

	String getParams() {
		return params;
	}
}

interface ActivityEventRepository extends JpaRepository<ActivityEvent, Long> {

	List<ActivityEvent> findByScanIdAndIdGreaterThanOrderByIdAsc(UUID scanId, long afterId, Limit limit);
}
