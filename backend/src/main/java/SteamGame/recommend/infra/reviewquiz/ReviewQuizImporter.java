package SteamGame.recommend.infra.reviewquiz;

import SteamGame.recommend.domain.guess.repository.ReviewQuizRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.DeserializationFeature;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class ReviewQuizImporter {
    private final ReviewQuizRepository repository;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;

    public ReviewQuizImporter(ReviewQuizRepository repository, ObjectMapper json, PlatformTransactionManager manager) {
        this.repository = repository;
        this.json = json;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public record Result(int total, int inserted, int unchanged, int rejected, List<String> errors) {
        public int exitCode() { return errors.isEmpty() ? 0 : 1; }
        public String summary(boolean apply) {
            return "review-quiz import: mode=" + (apply ? "apply" : "dry-run") + " total=" + total
                    + " inserted=" + inserted + " unchanged=" + unchanged + " rejected=" + rejected;
        }
    }
    private record Row(int line, Map<String, Object> values) {}

    public Result importFile(Path path, boolean apply) {
        List<String> errors = new ArrayList<>();
        Set<Integer> rejected = new HashSet<>();
        List<Row> rows = new ArrayList<>();
        Set<String> reviewIds = new HashSet<>();
        int total = 0;
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                int number = ++total;
                int before = errors.size();
                try {
                    JsonNode node = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(line);
                    Map<String, Object> values = validate(node, number, errors, reviewIds);
                    rows.add(new Row(number, values));
                } catch (RuntimeException e) {
                    errors.add("line " + number + ": invalid JSON record");
                }
                if (errors.size() > before) rejected.add(number);
            }
        } catch (Exception e) {
            errors.add("line " + (total + 1) + ": cannot read import file");
            rejected.add(total + 1);
        }
        final int count = total;
        try {
            return transaction.execute(status -> {
                repository.lockImports();
                List<Row> inserts = new ArrayList<>();
                int unchanged = 0;
                for (Row row : rows) {
                    Map<String, Object> values = row.values();
                    int before = errors.size();
                    if (values.get("appid") instanceof Long appid && !repository.gameExists(appid)) {
                        errors.add("line " + row.line() + ": unknown appid");
                    }
                    if (values.get("pos_review_id") instanceof String pos && values.get("neg_review_id") instanceof String neg) {
                        var existing = repository.findByReviewIds(pos, neg);
                        if (existing.size() == 1 && existing.getFirst().equals(values)) unchanged++;
                        else if (!existing.isEmpty()) errors.add("line " + row.line() + ": reviewId conflict");
                        else inserts.add(row);
                    }
                    if (errors.size() > before) rejected.add(row.line());
                }
                if (!errors.isEmpty()) {
                    status.setRollbackOnly();
                    return new Result(count, 0, unchanged, rejected.size(), List.copyOf(errors));
                }
                for (Row row : inserts) repository.insert(row.values());
                if (!apply) status.setRollbackOnly();
                return new Result(count, inserts.size(), unchanged, 0, List.of());
            });
        } catch (RuntimeException e) {
            errors.add("line 0: import transaction failed (" + e.getClass().getSimpleName() + ")");
            return new Result(count, 0, 0, Math.max(1, rejected.size()), List.copyOf(errors));
        }
    }

    private Map<String, Object> validate(JsonNode n, int line, List<String> errors, Set<String> ids) {
        Map<String, Object> v = new LinkedHashMap<>();
        if (n == null || !n.isObject()) {
            errors.add("line " + line + ": expected JSON object");
            return v;
        }
        require(n.path("schema").isIntegralNumber() && n.path("schema").canConvertToInt()
                && n.path("schema").intValue() == 1, line, "schema must be 1", errors);
        String batch = text(n,"batchId",64,line,errors);
        require(batch.matches("^[a-z0-9][a-z0-9-]{2,63}$"),line,"invalid batchId",errors);
        v.put("batch_id",batch);
        require(n.path("appid").isIntegralNumber() && n.path("appid").canConvertToLong(),line,"appid must be an integer",errors);
        if (n.path("appid").isIntegralNumber() && n.path("appid").canConvertToLong()) v.put("appid",n.path("appid").asLong());
        require("APPROVED".equals(n.path("decision").asText()),line,"decision must be APPROVED",errors);
        v.put("status","APPROVED");
        JsonNode checks=n.path("checks");
        for (String key : List.of("deterministic","model","translation")) {
            require((key.equals("model") ? "SUITABLE" : "PASS").equals(checks.path(key).asText()),line,"checks."+key+" failed",errors);
        }
        review(n.path("positive"),"pos",true,line,errors,ids,v);
        review(n.path("negative"),"neg",false,line,errors,ids,v);
        for (String key : List.of("reviewModel","reviewPromptVersion","translationModel","translationPromptVersion")) {
            String column = key.replaceAll("([a-z])([A-Z])","$1_$2").toLowerCase(Locale.ROOT);
            v.put(column,text(n,key,key.endsWith("Model") ? 100 : 32,line,errors));
        }
        v.put("fetched_at",instant(n,"fetchedAt",line,errors));
        v.put("approved_at",instant(n,"approvedAt",line,errors));
        return v;
    }

    private void review(JsonNode n, String prefix, boolean positive, int line, List<String> errors,
                        Set<String> ids, Map<String, Object> v) {
        String id=text(n,"reviewId",32,line,errors);
        require(id.matches("[0-9]+"),line,prefix+" reviewId must be a numeric string",errors);
        if (!id.isBlank()) require(ids.add(id),line,"duplicate reviewId "+id,errors);
        v.put(prefix+"_review_id",id);
        String language=text(n,"language",32,line,errors);
        require(language.equals("english"),line,prefix+" language must be english",errors);
        v.put(prefix+"_language",language);
        require(n.path("votedUp").isBoolean() && n.path("votedUp").asBoolean()==positive,line,prefix+" wrong votedUp",errors);
        v.put(prefix+"_created_at",instant(n,"createdAt",line,errors));
        for (String key : List.of("text","textKo")) {
            String content=text(n,key,Integer.MAX_VALUE,line,errors);
            String hash=text(n,key+"Sha256",64,line,errors);
            require(hash.matches("[0-9a-f]{64}") && hash.equals(sha256(content)),line,prefix+" "+key+" hash mismatch",errors);
            String column=prefix+(key.equals("text") ? "_text" : "_text_ko");
            v.put(column,content);
            v.put(column+"_sha256",hash);
        }
    }

    private static String text(JsonNode n, String key, int max, int line, List<String> errors) {
        JsonNode value=n.path(key);
        String text=value.isString() ? value.asText() : "";
        require(!text.isBlank() && text.length()<=max && text.indexOf('\0')<0,line,"invalid or missing "+key,errors);
        return text;
    }
    private static Instant instant(JsonNode n, String key, int line, List<String> errors) {
        try {
            // PostgreSQL의 마이크로초 정밀도와 맞춰 같은 파일을 다시 가져올 때 거짓 충돌을 막는다
            return Instant.parse(text(n,key,100,line,errors)).truncatedTo(ChronoUnit.MICROS);
        } catch (RuntimeException e) {
            errors.add("line "+line+": invalid instant "+key);
            return null;
        }
    }
    private static void require(boolean condition, int line, String message, List<String> errors) {
        if (!condition) errors.add("line "+line+": "+message);
    }
    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
