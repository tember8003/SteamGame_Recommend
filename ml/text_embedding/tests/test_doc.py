from text_embedding.doc import build_doc


def test_build_doc_composes_all_fields_with_sorted_tags():
    doc = build_doc(
        "Hades",
        "Action, Indie",
        ["Roguelike", "Action"],
        "A rogue-like dungeon crawler",
        1000,
    )

    assert doc == (
        "Hades\n"
        "Genres: Action, Indie\n"
        "Tags: Action, Roguelike\n"
        "A rogue-like dungeon crawler"
    )


def test_build_doc_skips_missing_genres_or_tags():
    without_genres = build_doc("Hades", None, ["Indie", "Action"], "Fast combat")
    assert without_genres == "Hades\nTags: Action, Indie\nFast combat"

    without_tags = build_doc("Hades", "Action", [], "Fast combat")
    assert without_tags == "Hades\nGenres: Action\nFast combat"


def test_build_doc_truncates_description_over_max_chars():
    long_desc = "x" * 1200
    doc_default = build_doc("G", None, [], long_desc)
    assert doc_default == "G\n" + ("x" * 1000)

    doc_custom = build_doc("G", None, [], "x" * 50, max_chars=10)
    assert doc_custom == "G\n" + ("x" * 10)


def test_build_doc_only_name_skips_blank_fields():
    doc = build_doc("Only Name", "   ", [], "  ", 1000)
    assert doc == "Only Name"


def test_build_doc_all_empty_returns_empty_string():
    assert build_doc(None, None, None, None, 1000) == ""
    assert build_doc("  ", "", [], "   ", 1000) == ""


def test_build_doc_trims_whitespace_and_sorts_tags():
    doc = build_doc("  Portal  ", "  Puzzle, Sci-fi  ", ["Story Rich", "First-Person", "Co-op"], "  Think with portals  ")
    assert doc == (
        "Portal\n"
        "Genres: Puzzle, Sci-fi\n"
        "Tags: Co-op, First-Person, Story Rich\n"
        "Think with portals"
    )
