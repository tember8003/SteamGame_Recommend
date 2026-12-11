package SteamGame.recommend.infra.reviewquiz;

import SteamGame.recommend.infra.crawler.DetailCrawlerRunner;
import SteamGame.recommend.infra.crawler.CatalogSyncRunner;
import SteamGame.recommend.infra.embedding.EmbeddingBackfillRunner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class ReviewQuizImportRunnerGatingTest {
    final ApplicationContextRunner context=new ApplicationContextRunner()
            .withBean(ReviewQuizImporter.class,() -> mock(ReviewQuizImporter.class))
            .withUserConfiguration(ReviewQuizImportRunner.class,DetailCrawlerRunner.class,
                    CatalogSyncRunner.class,EmbeddingBackfillRunner.class);
    @Test void missingPropertyDoesNotActivateImporter() {
        context.run(c -> assertThat(c).doesNotHaveBean(ReviewQuizImportRunner.class));
    }
    @Test void blankPropertyDoesNotActivateImporter() {
        context.withPropertyValues("app.review-quiz.import= ").run(c -> assertThat(c).doesNotHaveBean(ReviewQuizImportRunner.class));
    }
    @Test void importPropertyActivatesOnlyImporter() {
        context.withPropertyValues("app.review-quiz.import=items.jsonl").run(c -> {
            assertThat(c).hasSingleBean(ReviewQuizImportRunner.class)
                    .doesNotHaveBean(DetailCrawlerRunner.class).doesNotHaveBean(CatalogSyncRunner.class)
                    .doesNotHaveBean(EmbeddingBackfillRunner.class);
        });
    }
}
