package SteamGame.recommend.infra.api;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class SteamTagCatalogTest {

    @Test
    void tagsHaveNoDuplicates() {
        assertThat(new HashSet<>(SteamTagCatalog.TAGS)).hasSameSizeAs(SteamTagCatalog.TAGS);
        assertThat(SteamTagCatalog.TAGS).hasSize(71);
    }

    // 목록에 DB 에 없는 이름(예전 MMO)이 있으면 모든 태그를 가진 게임을 찾는 쿼리가 늘 비므로 운영 이름표와 맞춘다
    @Test
    void allTagsExistInProdTagNames() throws IOException {
        assertThat(prodTagNames()).containsAll(SteamTagCatalog.TAGS);
    }

    @Test
    void containsVisualStyleTags() {
        assertThat(SteamTagCatalog.TAGS)
                .contains("2.5D", "Isometric", "Top-Down", "Hand-drawn", "Massively Multiplayer")
                .doesNotContain("MMO");
    }

    static Set<String> prodTagNames() throws IOException {
        try (InputStream in = new ClassPathResource("taste/prod-tag-names.txt").getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
        }
    }

    @Test
    void canonicalIgnoresCase() {
        assertThat(SteamTagCatalog.canonical("co-op")).contains("Co-op");
        assertThat(SteamTagCatalog.canonical("  rpg ")).contains("RPG");
    }

    @Test
    void canonicalRejectsTagsOutsideCatalog() {
        assertThat(SteamTagCatalog.canonical("MOBA")).isEmpty();
        assertThat(SteamTagCatalog.canonical(null)).isEmpty();
    }

    @Test
    void sanitizeNormalizesDropsUnknownAndDeduplicates() {
        assertThat(SteamTagCatalog.sanitize(List.of("rpg", "RPG", "MOBA", "Horror"), 10))
                .containsExactly("RPG", "Horror");
    }

    @Test
    void sanitizeWithNonPositiveMaxReturnsEmpty() {
        assertThat(SteamTagCatalog.sanitize(List.of("RPG", "Horror"), 0)).isEmpty();
    }

    @Test
    void sanitizeTreatsNullAsEmpty() {
        assertThat(SteamTagCatalog.sanitize(null, 10)).isEmpty();
    }

    @Test
    void sanitizeKeepsFirstMaxTags() {
        List<String> twelve = IntStream.range(0, 12).mapToObj(SteamTagCatalog.TAGS::get).toList();

        assertThat(SteamTagCatalog.sanitize(twelve, 10)).containsExactlyElementsOf(twelve.subList(0, 10));
    }
}
