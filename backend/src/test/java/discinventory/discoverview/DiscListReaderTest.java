package discinventory.discoverview;

import static org.assertj.core.api.Assertions.assertThat;

import discinventory.testing.AppTest;
import discinventory.testing.SampleDiscs;
import discinventory.testing.WatchedReads;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@AppTest
class DiscListReaderTest {

  @Autowired private DiscListReader reader;

  @BeforeEach
  void startWatching() {
    WatchedReads.restart();
  }

  @AfterEach
  void removeSamples() {
    WatchedReads.restart();
    SampleDiscs.removeAll();
  }

  @Test
  void aRowHoldsEverythingTheListShows() {
    int mold = SampleDiscs.mold("Trail", SampleDiscs.manufacturer("Example Discs"));
    int id = SampleDiscs.disc(mold, "Fission", 175, "F-175-Bu");

    assertThat(reader.read(0, 50).items())
        .containsExactly(new DiscSummary(id, "Trail", "Example Discs", "Fission", 175, "F-175-Bu"));
  }

  @Test
  void discsAreInOrderIgnoringCapitalsWithMissingAndBlankLast() {
    int alpha = SampleDiscs.manufacturer("alpha");
    int beta = SampleDiscs.manufacturer("Beta");
    int blankMaker = SampleDiscs.manufacturer(" ");
    int anvil = SampleDiscs.mold("anvil", alpha);
    int bolt = SampleDiscs.mold("Bolt", alpha);
    int noMoldNameButMaker = SampleDiscs.mold("", alpha);
    // Added out of order, so that the order can only come from the read.
    List<Integer> expected = new ArrayList<>();
    int nothing = SampleDiscs.disc(null, null, null, null);
    int noMaker = SampleDiscs.disc(SampleDiscs.mold("Crave", null), null, null, "A");
    int blankMakerDisc = SampleDiscs.disc(SampleDiscs.mold("Aardvark", blankMaker), "x", 1, "A");
    int betaDisc = SampleDiscs.disc(SampleDiscs.mold("Aardvark", beta), null, null, "A");
    int blankMold = SampleDiscs.disc(noMoldNameButMaker, null, null, "A");
    int missingKey = SampleDiscs.disc(anvil, null, null, null);
    int blankKey = SampleDiscs.disc(anvil, null, null, "  ");
    int boltDisc = SampleDiscs.disc(bolt, null, null, "A");
    int keyB = SampleDiscs.disc(anvil, null, null, "B");
    int keyC = SampleDiscs.disc(anvil, null, null, "c");
    int keyA = SampleDiscs.disc(anvil, null, null, "a");
    int keyCapitalA = SampleDiscs.disc(anvil, null, null, "A");
    expected.addAll(List.of(keyA, keyCapitalA, keyB, keyC, missingKey, blankKey));
    expected.addAll(List.of(boltDisc, blankMold, betaDisc));
    expected.addAll(List.of(blankMakerDisc, noMaker, nothing));

    assertThat(reader.read(0, 50).items())
        .extracting(DiscSummary::id)
        .containsExactlyElementsOf(expected);
  }

  @Test
  void blankTextCountsAsMissing() {
    SampleDiscs.disc(SampleDiscs.mold(" ", SampleDiscs.manufacturer("")), "  ", null, "");

    DiscSummary row = reader.read(0, 50).items().getFirst();

    assertThat(row).isEqualTo(new DiscSummary(row.id(), null, null, null, null, null));
  }

  @Test
  void pagesNeverRepeatOrSkipEvenWhenEveryDiscLooksTheSame() {
    int mold = SampleDiscs.mold("Trail", null);
    List<Integer> added = new ArrayList<>();
    for (int i = 0; i < 25; i++) {
      added.add(SampleDiscs.disc(mold, null, null, "same"));
    }

    List<Integer> seen = new ArrayList<>();
    for (int page = 0; page < 4; page++) {
      reader.read(page, 7).items().forEach(row -> seen.add(row.id()));
    }

    assertThat(seen).containsExactlyElementsOf(added);
  }

  @Test
  void aPagePastTheEndIsEmptyWithTheRightTotal() {
    SampleDiscs.many(SampleDiscs.mold("Trail", null), 3);

    assertThat(reader.read(1, 50)).isEqualTo(new DiscPage(List.of(), 1, 50, 3));
    assertThat(reader.read(Integer.MAX_VALUE, 100))
        .isEqualTo(new DiscPage(List.of(), Integer.MAX_VALUE, 100, 3));
  }

  @Test
  void aFullPageTakesTwoReads() {
    int maker = SampleDiscs.manufacturer("Example Discs");
    for (int i = 0; i < 100; i++) {
      SampleDiscs.disc(SampleDiscs.mold("Mold " + i, maker), null, null, null);
    }

    assertThat(reader.read(0, 100).items()).hasSize(100);

    assertThat(WatchedReads.statements()).hasSize(2);
  }

  @Test
  void aDiscAddedBetweenTheTwoReadsIsNotCounted() {
    int mold = SampleDiscs.mold("Trail", null);
    SampleDiscs.many(mold, 3);
    WatchedReads.beforeTheSecond(() -> SampleDiscs.disc(mold, null, null, "late"));

    DiscPage during = reader.read(0, 50);

    assertThat(during.items()).hasSize(3);
    assertThat(during.total()).isEqualTo(3);
    assertThat(reader.read(0, 50).total()).isEqualTo(4);
  }
}
