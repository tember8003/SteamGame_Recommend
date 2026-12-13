package SteamGame.recommend.domain.guess;

import SteamGame.recommend.domain.guess.repository.ReviewQuizRepository;
import SteamGame.recommend.infra.reviewquiz.ReviewQuizImporter;
import SteamGame.recommend.domain.metrics.repository.DashboardQueries;
import SteamGame.recommend.domain.metrics.repository.StatusQueries;
import SteamGame.recommend.domain.ops.OpsRepository;
import SteamGame.recommend.support.PostgresTestBase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.*;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.node.ObjectNode;
import java.nio.file.*;
import java.util.List;
import static SteamGame.recommend.domain.guess.ReviewQuizFixtures.*;
import static org.assertj.core.api.Assertions.*;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({DashboardQueries.class, StatusQueries.class, OpsRepository.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ReviewQuizImportTest extends PostgresTestBase {
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @TempDir Path dir;
    ReviewQuizImporter importer;
    ReviewQuizRepository repository;

    @BeforeEach void setup() {
        clean();
        jdbc.update("INSERT INTO games(appid,name,image_url) VALUES (990001,'Quiz game','image'),(990002,'Second','image')");
        repository = new ReviewQuizRepository(jdbc);
        importer = new ReviewQuizImporter(repository, JSON, transactions);
    }
    @AfterEach void clean() {
        jdbc.update("DELETE FROM review_quiz_items WHERE appid IN (990001,990002)");
        jdbc.update("DELETE FROM games WHERE appid IN (990001,990002)");
    }
    Path file(ObjectNode... rows) throws Exception {
        Path p = dir.resolve("items.jsonl");
        Files.write(p, List.of(rows).stream().map(JSON::writeValueAsString).toList());
        return p;
    }
    int count() { return jdbc.queryForObject("SELECT count(*) FROM review_quiz_items WHERE appid IN (990001,990002)", Integer.class); }

    @Test void dryRunInsertsThenRollsBack() throws Exception {
        var r = importer.importFile(file(item(990001,100)), false);
        assertThat(r.exitCode()).isZero();
        assertThat(r.inserted()).isEqualTo(1);
        assertThat(count()).isZero();
    }
    @Test void applyIsIdempotent() throws Exception {
        Path p = file(item(990001,100));
        assertThat(importer.importFile(p,true).inserted()).isEqualTo(1);
        var r = importer.importFile(p,true);
        assertThat(r.exitCode()).isZero();
        assertThat(r.unchanged()).isEqualTo(1);
        assertThat(count()).isEqualTo(1);
    }
    @Test void changedTextConflictsAndRollsBackOtherRows() throws Exception {
        importer.importFile(file(item(990001,100)),true);
        var changed = item(990001,100);
        ((ObjectNode)changed.get("positive")).put("text","Changed").put("textSha256",hash("Changed"));
        var r = importer.importFile(file(item(990002,200), changed),true);
        assertThat(r.exitCode()).isEqualTo(1);
        assertThat(r.errors()).anyMatch(e -> e.contains("line 2") && e.contains("conflict"));
        assertThat(count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT pos_text FROM review_quiz_items WHERE pos_review_id='100'",String.class))
                .isEqualTo("Excellent puzzles");
    }
    @ParameterizedTest
    @ValueSource(strings={"hash","decision","positiveVote","negativeVote","language","translation","unknownAppid",
            "schema","batch","checks","timestamp","metadata","numericId","sameIds","uppercaseHash","idType","appidType"})
    void invalidRecordRejectsWholeFile(String kind) throws Exception {
        var n = item(990001,100);
        var pos = (ObjectNode)n.get("positive");
        switch(kind) {
            case "hash" -> pos.put("textSha256","0".repeat(64));
            case "decision" -> n.put("decision","REJECTED");
            case "positiveVote" -> pos.put("votedUp",false);
            case "negativeVote" -> ((ObjectNode)n.get("negative")).put("votedUp",true);
            case "language" -> pos.put("language","koreana");
            case "translation" -> pos.put("textKo"," ");
            case "unknownAppid" -> n.put("appid",999999999);
            case "schema" -> n.put("schema",2);
            case "batch" -> n.put("batchId","BAD");
            case "checks" -> ((ObjectNode)n.get("checks")).put("model","UNSUITABLE");
            case "timestamp" -> n.put("approvedAt","yesterday");
            case "metadata" -> n.remove("translationModel");
            case "numericId" -> pos.put("reviewId","abc");
            case "sameIds" -> ((ObjectNode)n.get("negative")).put("reviewId","100");
            case "uppercaseHash" -> pos.put("textSha256",hash("Excellent puzzles").toUpperCase());
            case "idType" -> pos.put("reviewId",100);
            case "appidType" -> n.put("appid","990001");
        }
        var r = importer.importFile(file(item(990002,200),n),true);
        assertThat(r.exitCode()).isEqualTo(1);
        assertThat(r.errors()).anyMatch(e -> e.contains("line 2"));
        assertThat(count()).isZero();
    }
    @Test void duplicateReviewAcrossSidesInFileIsRejected() throws Exception {
        var n = item(990002,200);
        ((ObjectNode)n.get("negative")).put("reviewId","100");
        var r = importer.importFile(file(item(990001,100),n),true);
        assertThat(r.exitCode()).isEqualTo(1);
        assertThat(count()).isZero();
    }
    @Test void reusedReviewAcrossSidesInDatabaseIsConflict() throws Exception {
        importer.importFile(file(item(990001,100)),true);
        var n = item(990002,200);
        ((ObjectNode)n.get("negative")).put("reviewId","100");
        assertThat(importer.importFile(file(n),true).exitCode()).isEqualTo(1);
        assertThat(count()).isEqualTo(1);
    }
    @ParameterizedTest
    @ValueSource(strings={"batch_id","appid","status","pos_language","pos_created_at","pos_text_ko",
            "pos_text_sha256","pos_text_ko_sha256","neg_language","neg_created_at","neg_text",
            "neg_text_sha256","neg_text_ko","neg_text_ko_sha256","fetched_at","review_model",
            "review_prompt_version","translation_model","translation_prompt_version","approved_at"})
    void anyChangedStoredValueConflictsWithoutUpdatingSnapshot(String column) throws Exception {
        Path p=file(item(990001,100));
        importer.importFile(p,true);
        String replacement=switch(column) {
            case "appid" -> "990002";
            case "status" -> "'DISABLED'";
            case "pos_text_sha256","pos_text_ko_sha256","neg_text_sha256","neg_text_ko_sha256" -> "'"+"0".repeat(64)+"'";
            case "pos_created_at","neg_created_at","fetched_at","approved_at" -> "'2020-01-01T00:00:00Z'::timestamptz";
            default -> "'changed'";
        };
        jdbc.update("UPDATE review_quiz_items SET "+column+"="+replacement+" WHERE pos_review_id='100'");
        var r=importer.importFile(p,true);
        assertThat(r.exitCode()).isEqualTo(1);
        assertThat(r.errors()).containsExactly("line 1: reviewId conflict");
        assertThat(count()).isEqualTo(1);
    }
    @Test void fractionalInstantsRemainIdempotentAtPostgresPrecision() throws Exception {
        var n=item(990001,100).put("approvedAt","2026-12-11T10:00:00.123456789Z");
        Path p=file(n);
        assertThat(importer.importFile(p,true).exitCode()).isZero();
        assertThat(importer.importFile(p,true).unchanged()).isEqualTo(1);
        assertThat(count()).isEqualTo(1);
    }
    @Test void collectsAllErrorsWithLineNumbers() throws Exception {
        Path p = dir.resolve("bad.jsonl");
        Files.writeString(p,"not json\n"+JSON.writeValueAsString(item(990001,100).put("schema",2).put("decision","NO")));
        var r = importer.importFile(p,true);
        assertThat(r.exitCode()).isEqualTo(1);
        assertThat(r.rejected()).isEqualTo(2);
        assertThat(r.errors()).anyMatch(e -> e.contains("line 1"))
                .anyMatch(e -> e.contains("line 2") && e.contains("schema"))
                .anyMatch(e -> e.contains("line 2") && e.contains("decision"));
        assertThat(count()).isZero();
    }
    @Test void repositoryUsesOnlyApprovedDistinctGamesWithNameAndImage() throws Exception {
        importer.importFile(file(item(990001,100), item(990001,200),item(990002,300)),true);
        assertThat(repository.findApprovedCandidates()).extracting(c -> c.game().getAppid())
                .contains(990001L,990002L).doesNotHaveDuplicates();
        jdbc.update("UPDATE review_quiz_items SET status='DISABLED' WHERE appid=990002");
        assertThat(repository.findApprovedCandidates()).extracting(c -> c.game().getAppid()).containsExactly(990001L);
        jdbc.update("UPDATE games SET name=' ' WHERE appid=990001");
        assertThat(repository.findApprovedCandidates()).isEmpty();
        jdbc.update("UPDATE games SET name='Quiz',image_url=' ' WHERE appid=990001");
        assertThat(repository.findApprovedCandidates()).isEmpty();
    }
}
