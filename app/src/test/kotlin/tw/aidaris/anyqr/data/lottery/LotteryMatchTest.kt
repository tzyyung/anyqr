package tw.aidaris.anyqr.data.lottery

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Covers all 8 standard prize tiers + 增開六獎.
 * Uses synthetic but realistically-shaped winning numbers so the cascade /
 * multi-winner logic in matchInvoice() is exercised.
 */
class LotteryMatchTest {

    private val period = LotteryPeriod(
        period = "11405",
        tiers = listOf(
            PrizeTier("特別獎", 10_000_000L, listOf("12345678")),
            PrizeTier("特獎", 2_000_000L, listOf("87654321")),
            // Real 統一發票 has 3 頭獎 numbers per period.
            PrizeTier("頭獎", 200_000L, listOf("11111111", "22222222", "33333333")),
            PrizeTier("增開六獎", 200L, listOf("999")),
        ),
    )

    @Test fun specialPrize() {
        assertThat(matchInvoice("12345678", period)).isEqualTo(10_000_000L)
    }

    @Test fun grandPrize() {
        assertThat(matchInvoice("87654321", period)).isEqualTo(2_000_000L)
    }

    @Test fun firstPrize_full8() {
        assertThat(matchInvoice("11111111", period)).isEqualTo(200_000L)
    }

    @Test fun secondPrize_last7() {
        // Differ in 1st digit only → tail of 7
        assertThat(matchInvoice("91111111", period)).isEqualTo(40_000L)
    }

    @Test fun thirdPrize_last6() {
        assertThat(matchInvoice("99111111", period)).isEqualTo(10_000L)
    }

    @Test fun fourthPrize_last5() {
        assertThat(matchInvoice("99911111", period)).isEqualTo(4_000L)
    }

    @Test fun fifthPrize_last4() {
        assertThat(matchInvoice("99991111", period)).isEqualTo(1_000L)
    }

    @Test fun sixthPrize_last3() {
        assertThat(matchInvoice("99999111", period)).isEqualTo(200L)
    }

    @Test fun bonusSixthPrize_last3() {
        assertThat(matchInvoice("12345999", period)).isEqualTo(200L)
    }

    @Test fun noMatch() {
        assertThat(matchInvoice("87654300", period)).isEqualTo(0L)
    }

    @Test fun multipleHeadwinners_picksBestTail() {
        // 22222222 is the *second* 頭獎 number — without best-tail logic the
        // matcher could lock on "11111111" first (no match) and then fail to
        // realize the 8-digit hit on the second one.
        assertThat(matchInvoice("22222222", period)).isEqualTo(200_000L)
    }

    @Test fun multipleHeadwinners_secondBeatsFirst() {
        // Tail of 7 against 22222222, but only tail of 4 against 11111111.
        // Old code returned 1_000 (4-digit hit on first winner); should be 40_000.
        assertThat(matchInvoice("82222222", period)).isEqualTo(40_000L)
    }

    @Test fun bonusBeatsLowerSixthIfApplicable() {
        // 末3 = 999 hits 增開六獎 (200), no other tier matches → 200.
        assertThat(matchInvoice("88888999", period)).isEqualTo(200L)
    }
}
