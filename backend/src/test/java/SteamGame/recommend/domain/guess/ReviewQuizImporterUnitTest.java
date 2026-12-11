package SteamGame.recommend.domain.guess;

import SteamGame.recommend.domain.guess.repository.ReviewQuizRepository;
import SteamGame.recommend.infra.reviewquiz.ReviewQuizImporter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import tools.jackson.databind.node.ObjectNode;
import java.nio.file.*;
import java.util.*;
import static SteamGame.recommend.domain.guess.ReviewQuizFixtures.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReviewQuizImporterUnitTest {
    @TempDir Path dir;
    ReviewQuizRepository repository;
    Transactions transactions;
    ReviewQuizImporter importer;
    @BeforeEach void setup() {
        repository=mock(ReviewQuizRepository.class);
        transactions=new Transactions();
        importer=new ReviewQuizImporter(repository,JSON,transactions);
        lenient().when(repository.gameExists(990001)).thenReturn(true);
    }
    Path file(ObjectNode n) throws Exception {
        Path p=dir.resolve("import.jsonl"); Files.writeString(p,JSON.writeValueAsString(n)); return p;
    }
    @Test void defaultModeRollsBackAfterInsertAndReportsCounts() throws Exception {
        var r=importer.importFile(file(item(990001,100)),false);
        assertThat(r.exitCode()).isZero();
        assertThat(r.summary(false)).isEqualTo("review-quiz import: mode=dry-run total=1 inserted=1 unchanged=0 rejected=0");
        assertThat(transactions.rollbacks).isEqualTo(1);
        assertThat(transactions.commits).isZero();
        verify(repository).insert(anyMap());
    }
    @Test void applyCommitsValidRecord() throws Exception {
        var r=importer.importFile(file(item(990001,100)),true);
        assertThat(r.exitCode()).isZero();
        assertThat(r.inserted()).isEqualTo(1);
        assertThat(transactions.commits).isEqualTo(1);
    }
    @ParameterizedTest
    @ValueSource(strings={"schemaOverflow","trailingJson","hash","decision","votedUp","language","translation","metadata","timestamp","batch","checks","reviewId","unknownAppid"})
    void rejectsInvalidRecordAndRollsBack(String kind) throws Exception {
        var n=item(990001,100);
        var positive=(ObjectNode)n.get("positive");
        switch(kind) {
            case "schemaOverflow" -> n.put("schema",4294967297L);
            case "hash" -> positive.put("textSha256","0".repeat(64));
            case "decision" -> n.put("decision","NO");
            case "votedUp" -> positive.put("votedUp",false);
            case "language" -> positive.put("language","koreana");
            case "translation" -> positive.remove("textKo");
            case "metadata" -> n.remove("reviewModel");
            case "timestamp" -> n.put("approvedAt","yesterday");
            case "batch" -> n.put("batchId","BAD");
            case "checks" -> ((ObjectNode)n.get("checks")).put("translation","FAIL");
            case "reviewId" -> positive.put("reviewId",100);
            case "unknownAppid" -> n.put("appid",2);
        }
        Path p=file(n);
        if (kind.equals("trailingJson")) Files.writeString(p,Files.readString(p)+" {}");
        var r=importer.importFile(p,true);
        assertThat(r.exitCode()).isEqualTo(1);
        assertThat(r.errors()).allMatch(e -> e.startsWith("line 1:"));
        verify(repository,never()).insert(anyMap());
        assertThat(transactions.rollbacks).isEqualTo(1);
    }
    @Test void missingFileReturnsExitOne() {
        var r=importer.importFile(dir.resolve("absent"),true);
        assertThat(r.exitCode()).isEqualTo(1);
        assertThat(r.errors()).containsExactly("line 1: cannot read import file");
        verify(repository,never()).insert(anyMap());
    }
    @Test void schemaOverflowStillCollectsOtherFieldErrors() throws Exception {
        var r=importer.importFile(file(item(990001,100).put("schema",4294967297L).put("decision","NO")),true);
        assertThat(r.errors()).anyMatch(e -> e.contains("schema")).anyMatch(e -> e.contains("decision"));
    }
    @Test void rejectsTrailingJsonEvenWithApplicationJacksonDefaults() throws Exception {
        var mapper=tools.jackson.databind.json.JsonMapper.builder()
                .disable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
        importer=new ReviewQuizImporter(repository,mapper,transactions);
        Path p=file(item(990001,100));
        Files.writeString(p,Files.readString(p)+" {}");
        assertThat(importer.importFile(p,true).exitCode()).isEqualTo(1);
        verify(repository,never()).insert(anyMap());
    }
    static class Transactions extends AbstractPlatformTransactionManager {
        int commits,rollbacks;
        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected void doBegin(Object transaction,org.springframework.transaction.TransactionDefinition definition) {}
        @Override protected void doCommit(DefaultTransactionStatus status) { commits++; }
        @Override protected void doRollback(DefaultTransactionStatus status) { rollbacks++; }
    }
}
