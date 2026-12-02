package io.github.ncibioussama.triagewarden.finding;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface ProjectRepository extends JpaRepository<Project, UUID> {

	List<Project> findAllByOrderByNameAsc();

	Optional<Project> findFirstByOrderByCreatedAtAsc();

	Optional<Project> findByNameIgnoreCase(String name);
}
