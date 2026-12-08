package SteamGame.recommend.infra.api;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class SteamTagCatalogTest {

    @Test
    void tagsHaveNoDuplicates() {
        assertThat(new HashSet<>(SteamTagCatalog.TAGS)).hasSameSizeAs(SteamTagCatalog.TAGS);
        assertThat(SteamTagCatalog.TAGS).hasSize(67);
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
