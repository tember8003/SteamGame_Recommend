package SteamGame.recommend.infra.reviewquiz;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.stereotype.Component;
import java.nio.file.Path;

@Slf4j
@Component
@Conditional(ReviewQuizImportRunner.ImportFileSet.class)
public class ReviewQuizImportRunner implements ApplicationRunner {
    private final ReviewQuizImporter importer;
    private final ConfigurableApplicationContext context;
    private final String file;
    private final boolean apply;

    public ReviewQuizImportRunner(ReviewQuizImporter importer, ConfigurableApplicationContext context,
                                 @Value("${app.review-quiz.import}") String file,
                                 @Value("${app.review-quiz.apply:false}") boolean apply) {
        this.importer=importer;
        this.context=context;
        this.file=file;
        this.apply=apply;
    }

    @Override public void run(ApplicationArguments args) {
        int code=1;
        try {
            var result=importer.importFile(Path.of(file),apply);
            result.errors().forEach(log::error);
            log.info(result.summary(apply));
            code=result.exitCode();
        } catch (RuntimeException e) {
            log.error("line 0: invalid import path or import failure");
            log.info("review-quiz import: mode={} total=0 inserted=0 unchanged=0 rejected=1",apply ? "apply" : "dry-run");
        }
        final int resultCode=code;
        int exitCode=SpringApplication.exit(context,() -> resultCode);
        System.exit(exitCode);
    }

    // 빈 기본값 때문에 평상시 서버 실행이 import 모드로 종료되지 않게 한다
    public static class ImportFileSet implements Condition {
        @Override public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return !context.getEnvironment().getProperty("app.review-quiz.import","").isBlank();
        }
    }
}
