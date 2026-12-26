package com.laiyingde.training;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

public class SiteRoundTripTest {
    @Test public void parseSiteAndExportPhoneBackup() throws Exception {
        Path dir = Path.of(System.getenv("HUB_FIXTURE_DIR"));
        JSONObject input = new JSONObject(new String(Files.readAllBytes(dir.resolve("fixture.json")), UTF_8));
        JSONObject backup = input.getJSONObject("gangjiBackup");
        Workout w = Backup.finished(backup.getJSONArray("history").getJSONObject(0));
        assertNotNull(w);
        // Recreate the first two completion events through the production state machine.
        // The third set is already stored in kept[] after a movement was removed.
        long end = w.endedAt;
        w.endedAt = 0;
        for (int id : new int[]{1, 2}) {
            long at = ((Number) w.marks.getJSONObject(String.valueOf(id)).remove("at")).longValue();
            w.find(id).put(3, 0);
            JSONObject event = Wire.object("op", "done", "epoch", w.epoch, "session", w.session,
                    "i", id, "value", 1, "expected", 0, "at", at);
            assertEquals("ok", w.apply(event, at + 250));
            assertEquals(at, w.marks.getJSONObject(String.valueOf(id)).getLong("at"));
        }
        w.end(end, true);
        JSONObject details = HealthHub.workout(w.startedAt, w.endedAt).extract(input.getJSONObject("hrExport"));
        JSONObject recovery = HealthHub.recovery(LocalDate.parse("2025-12-07")).extract(input.getJSONObject("recExport"));
        Files.write(dir.resolve("phone.json"), Wire.object("chart", details, "recovery", recovery).toString().getBytes(UTF_8));
        JSONArray plans = backup.getJSONArray("templates");
        plans.getJSONObject(0).put("id", plans.getJSONObject(0).getLong("ref"));
        JSONObject local = Backup.build(backup.getJSONObject("app"), plans, List.of(w),
                backup.getJSONObject("personal").put("name", "private"), backup.getLong("exportedAt"));
        JSONObject payload = CloudSync.payload(local);
        assertFalse(payload.getJSONObject("personal").has("name"));
        Files.write(dir.resolve("backup.gz"), CloudSync.gzip(payload.toString().getBytes(UTF_8)));
    }
}
