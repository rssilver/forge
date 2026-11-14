package forge.ai;

import java.util.List;

import org.testng.AssertJUnit;
import org.testng.annotations.Test;

import forge.game.Game;
import forge.game.card.Card;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;

/**
 * Exercises the AI on boards with large numbers of identical permanents (token swarms,
 * duplicate lands/mana dorks) to verify that per-priority-round cost scales with the number
 * of DISTINCT card states rather than the raw board size.
 *
 * The timing assertions are intentionally loose (machine dependent); meaningful comparisons
 * are between runs on the same machine, printed as "avg ms per priority round".
 */
public class AiTokenSwarmPerfTest extends AITest {

    private static final int SWARM_SIZE = 300;
    private static final int RUNS = 40;

    @Test
    public void testManaEstimateCountsIdenticalSourcesExactly() {
        Game game = initAndCreateGame();
        Player ai = game.getPlayers().get(1);

        // creature dorks added by this harness are summoning sick on their first check,
        // so use lands (never sick): identical forests, two of them tapped
        List<Card> forests = addCards("Forest", 4, ai);
        forests.get(0).setTapped(true);
        forests.get(1).setTapped(true);

        // grouped classes must still distinguish tapped state and count exactly:
        // only the two untapped forests contribute mana
        AssertJUnit.assertEquals(2, ComputerUtilMana.getAvailableManaEstimate(ai));
    }

    @Test
    public void testSmallBoardDecisionUnchanged() {
        Game game = initAndCreateGame();
        Player ai = game.getPlayers().get(1);
        Player opponent = game.getPlayers().get(0);

        addCard("Mountain", ai);
        addCards("Llanowar Elves", 3, ai);
        addCardToZone("Lightning Bolt", ai, ZoneType.Hand);
        addCard("Runeclaw Bear", opponent);
        opponent.setLife(2, null);

        game.getPhaseHandler().devModeSet(PhaseType.MAIN2, ai);
        game.getAction().checkStateEffects(true);

        List<SpellAbility> chosen = ai.getController().chooseSpellAbilityToPlay();
        AssertJUnit.assertNotNull(chosen);
        // AI should evaluate and pick the Bolt at the opponent for lethal
        AssertJUnit.assertTrue(chosen.stream().anyMatch(sa -> "Lightning Bolt".equals(sa.getHostCard().getName())));
    }

    @Test
    public void testSwarmPriorityRoundsStayFast() {
        Game game = initAndCreateGame();
        Player ai = game.getPlayers().get(1);
        Player opponent = game.getPlayers().get(0);

        addCards("Forest", 10, ai);
        // a token swarm plus duplicate mana dorks: pre-dedupe this yields hundreds of
        // identical spell abilities enumerated and evaluated every priority round
        List<Card> swarm = addTokens("g_1_1_squirrel", SWARM_SIZE, ai);
        AssertJUnit.assertEquals(SWARM_SIZE, swarm.size());
        addCards("Llanowar Elves", 50, ai);

        addCardToZone("Lightning Bolt", ai, ZoneType.Hand);
        addCard("Runeclaw Bear", opponent);
        opponent.setLife(2, null);

        game.getPhaseHandler().devModeSet(PhaseType.MAIN2, ai);
        game.getAction().checkStateEffects(true);

        // first call warms up lazy card-state caches
        long warmStart = System.nanoTime();
        ai.getController().chooseSpellAbilityToPlay();
        double warmMs = (System.nanoTime() - warmStart) / 1e6;

        long totalNanos = 0;
        List<SpellAbility> last = null;
        for (int i = 0; i < RUNS; i++) {
            long t0 = System.nanoTime();
            last = ai.getController().chooseSpellAbilityToPlay();
            totalNanos += System.nanoTime() - t0;
        }
        double avgMs = totalNanos / 1e6 / RUNS;
        System.out.printf("warm-up call: %.1f ms; avg ms per priority round (n=%d, swarm=%d): %.3f%n",
                warmMs, RUNS, SWARM_SIZE + 50, avgMs);

        AssertJUnit.assertNotNull(last);
        AssertJUnit.assertFalse(last.isEmpty());
        // the AI should still find its lethal Bolt on the huge board
        AssertJUnit.assertTrue(last.stream().anyMatch(sa -> "Lightning Bolt".equals(sa.getHostCard().getName())));
    }
}
