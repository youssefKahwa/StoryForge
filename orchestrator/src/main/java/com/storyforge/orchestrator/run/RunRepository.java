package com.storyforge.orchestrator.run;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RunRepository extends JpaRepository<Run, Long> {

    Optional<Run> findFirstByStatusOrderByCreatedAtAsc(RunStatus status);

    List<Run> findByStatus(RunStatus status);

    List<Run> findAllByOrderByCreatedAtDesc();

    @Modifying
    @Query("delete from Revision r where r.runId = :id")
    void deleteRevisions(@Param("id") Long id);

    @Modifying
    @Query("delete from StageExecution e where e.runId = :id")
    void deleteExecutions(@Param("id") Long id);

    /** What a deleted video cost stays in the totals. */
    @Modifying
    @Query("update CostEntry c set c.runId = null where c.runId = :id")
    void detachCosts(@Param("id") Long id);
}
