package com.storyforge.orchestrator.api;

import com.storyforge.orchestrator.dto.CreateRunRequest;
import com.storyforge.orchestrator.dto.DeleteRunsRequest;
import com.storyforge.orchestrator.dto.DeletedRunsDto;
import com.storyforge.orchestrator.dto.RunDetailDto;
import com.storyforge.orchestrator.dto.RunDto;
import com.storyforge.orchestrator.dto.ShelveRequest;
import com.storyforge.orchestrator.run.PublicationService;
import com.storyforge.orchestrator.run.RunLibrary;
import com.storyforge.orchestrator.run.RunQueryService;
import com.storyforge.orchestrator.run.RunService;
import com.storyforge.orchestrator.stage.Stage;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/runs")
public class RunController {

    private final RunService runs;
    private final RunQueryService queries;
    private final PublicationService publications;
    private final com.storyforge.orchestrator.run.RunWorker worker;
    private final RunLibrary library;

    public RunController(RunService runs, RunQueryService queries, PublicationService publications,
                         com.storyforge.orchestrator.run.RunWorker worker, RunLibrary library) {
        this.library = library;
        this.worker = worker;
        this.runs = runs;
        this.queries = queries;
        this.publications = publications;
    }

    @GetMapping
    public List<RunDto> list() {
        return queries.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RunDto create(@Valid @RequestBody CreateRunRequest request) {
        return queries.summary(runs.create(request).getId());
    }

    /** Puts videos away (to publish, on YouTube) or back in the studio. */
    @PostMapping("/shelf")
    public List<RunDto> shelve(@Valid @RequestBody ShelveRequest request) {
        library.shelve(request.ids(), request.shelf());
        return queries.list();
    }

    @PostMapping("/delete")
    public DeletedRunsDto delete(@Valid @RequestBody DeleteRunsRequest request) {
        List<Long> deleted = new ArrayList<>();
        List<DeletedRunsDto.Problem> problems = new ArrayList<>();
        for (Long id : request.ids()) {
            try {
                library.delete(id);
                deleted.add(id);
            } catch (IllegalStateException | NotFoundException e) {
                problems.add(new DeletedRunsDto.Problem(id, e.getMessage()));
            }
        }
        return new DeletedRunsDto(deleted, problems);
    }

    @GetMapping("/{id}")
    public RunDetailDto get(@PathVariable long id) {
        return queries.detail(id);
    }

    @PostMapping("/{id}/cancel")
    public RunDto cancel(@PathVariable long id) {
        runs.cancel(id);
        worker.interrupt(id);
        return queries.summary(id);
    }

    @PostMapping("/{id}/resume")
    public RunDto resume(@PathVariable long id) {
        stopped(id);
        runs.resume(id);
        return queries.summary(id);
    }

    /** After "Few film clips": go on, with drawings where the film cannot be shown. */
    @PostMapping("/{id}/drawings")
    public RunDto goOnWithDrawings(@PathVariable long id) {
        stopped(id);
        runs.goOnWithDrawings(id);
        return queries.summary(id);
    }

    @PostMapping("/{id}/veto")
    public RunDto veto(@PathVariable long id) {
        publications.veto(id);
        return queries.summary(id);
    }

    @PostMapping("/{id}/stages/{stage}/rerun")
    public RunDto rerun(@PathVariable long id, @PathVariable String stage,
                        @RequestParam(defaultValue = "false") boolean fresh) {
        Stage target = Stage.fromFolder(stage)
                .orElseThrow(() -> new IllegalArgumentException("Unknown stage " + stage));
        stopped(id);
        runs.rerunFrom(id, target, fresh);
        return queries.summary(id);
    }

    /** A cancelled run's step may still be finishing: starting it again now would remove files that step still uses. */
    private void stopped(long id) {
        if (worker.worksOn(id)) {
            throw new IllegalStateException("Run " + id + " is still stopping its current step; try again in a moment");
        }
    }
}
