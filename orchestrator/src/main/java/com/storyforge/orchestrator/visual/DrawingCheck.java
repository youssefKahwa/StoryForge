package com.storyforge.orchestrator.visual;

import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.media.ContactSheet;
import com.storyforge.orchestrator.model.VisualBible;
import com.storyforge.orchestrator.provider.llm.LlmRouter;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageContext;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Claude looks at every drawing next to its sentence. The picture model draws six fingers, letters that are no letters and
 * people who are not in the story; a viewer sees that at once.
 */
@Component
public class DrawingCheck {

    /** One drawing: what is said over it and what it was asked to show. */
    public record Drawing(String shotId, Path file, String said, String asked) {
    }

    public record Wrong(String shot, String why, String better) {
    }

    public record Answer(List<Wrong> wrong) {
    }

    private static final int PER_CALL = 4 * ContactSheet.COLS * ContactSheet.ROWS;
    private static final Logger log = LoggerFactory.getLogger(DrawingCheck.class);

    private final LlmRouter llm;
    private final JsonMapper json;
    private final Path work;

    public DrawingCheck(LlmRouter llm, JsonMapper json, StoryForgeProperties properties) {
        this.llm = llm;
        this.json = json;
        this.work = Path.of(properties.llm().claudeCode().workDir()).toAbsolutePath().resolve("drawings");
    }

    /** The drawings that cannot be shown, each with a better description; empty when the look itself failed. */
    public Map<String, String> wrong(StageContext context, List<Drawing> drawings, VisualBible bible) {
        Map<String, String> out = new LinkedHashMap<>();
        for (int from = 0; from < drawings.size(); from += PER_CALL) {
            List<Drawing> batch = drawings.subList(from, Math.min(drawings.size(), from + PER_CALL));
            try {
                Path dir = work.resolve("run_" + context.run().id());
                Files.createDirectories(dir);
                List<ContactSheet.Tile> tiles = new ArrayList<>();
                batch.forEach(d -> tiles.add(new ContactSheet.Tile(number(d.shotId()), d.file())));
                // Named by what is on them: the answer is cached by the prompt, which only holds the file names.
                List<Path> sheets = ContactSheet.draw(tiles, dir, "drawings_" + fingerprint(batch) + "_");
                Answer answer = llm.json(context, Stage.ASSETS, "drawing_check", Map.of(
                        "bible", json.writeValueAsString(bible),
                        "sheets", sheets.stream().map(Path::toString).collect(Collectors.joining("\n")),
                        "drawings", batch.stream().map(d -> String.join(" | ", number(d.shotId()), d.said(), d.asked()))
                                .collect(Collectors.joining("\n"))), Answer.class);
                for (Wrong wrong : answer.wrong() == null ? List.<Wrong>of() : answer.wrong()) {
                    String id = wrong.shot() == null ? "" : wrong.shot().replaceAll("\\D", "");
                    batch.stream().filter(d -> number(d.shotId()).equals(id)).findFirst().ifPresent(d -> {
                        log.info("Run {} {}: drawing not used: {}", context.run().id(), d.shotId(), wrong.why());
                        out.put(d.shotId(), wrong.better() == null || wrong.better().isBlank() ? d.asked()
                                : wrong.better().strip());
                    });
                }
            } catch (IOException | RuntimeException e) {
                log.warn("Run {}: {} drawing(s) were not looked at: {}", context.run().id(), batch.size(),
                        e.getMessage());
            }
        }
        return out;
    }

    private static String fingerprint(List<Drawing> drawings) throws IOException {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        for (Drawing drawing : drawings) {
            crc.update(Files.readAllBytes(drawing.file()));
        }
        return Long.toHexString(crc.getValue());
    }

    private static String number(String shotId) {
        return shotId.replaceAll("\\D", "");
    }
}
