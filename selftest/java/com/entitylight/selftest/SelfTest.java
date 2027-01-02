// `SelfTest.java`: Plays through all situations automatically and compares the light of the server and the client.
// Shared by all versions except 1.7.10, everything that depends on the version is in the class `Game` of each project
package com.entitylight.selftest;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;

final class SelfTest implements Runnable {
    // The longest time to wait for something, in milliseconds
    private static final long TIMEOUT = 20000;

    // The longest time the game may take to close, in milliseconds
    private static final long EXIT_TIMEOUT = 30000;

    // The height of the first block above the ground
    private static final int GROUND = Game.GROUND;

    // The center of the room with the painting, the player usually stays far away from it
    private static final int ROOM = 130;

    private final List<String> report = new ArrayList<>();
    private int failures;

    /**
     * Run all checks, write the report and close the game
     */
    @Override
    public void run() {
        try {
            if (Game.CAN_LEAVE_EARLY) {
                checkLeavingEarly();
            }
            Game.openWorld(true);
            checkPlayer();
            checkPainting();
            checkMinecart();
            checkDistance();
            checkChunkReload();
            checkLogout();
            takePictures();
            checkRespawn();
            checkDimension();
            checkLeaving();
            Game.teleport(0, GROUND + 2, 0);
            report.add(String.format("INFO  ms per block a player moves on the client: %.2f", Game.measureMoving(60, GROUND + 3, 0)));
        } catch (Throwable e) {
            e.printStackTrace();
            expect("test finished without an exception", "yes", e.toString());
        }

        report.add(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        try {
            Files.write(new File("report.txt").toPath(), report, StandardCharsets.UTF_8);
        } catch (Exception e) {
            e.printStackTrace();
        }
        killLater();
        Game.exit();
    }

    /**
     * End the process if the game does not close in time
     */
    private void killLater() {
        Thread thread = new Thread(() -> {
            try {
                Thread.sleep(EXIT_TIMEOUT);
            } catch (InterruptedException e) {
                return;
            }
            Game.kill();
        }, "SelfTest Exit");
        // Do not keep the process alive if the game closes normally
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * The game closes normally while the chunks around the player are still loading
     */
    private void checkLeavingEarly() throws Exception {
        for (int i = 1; i <= 8; i++) {
            Game.openWorld(true);
            Game.teleport(2000, GROUND + 2, 0);
            Thread.sleep(300);
            // This throws an exception if it takes too long
            Game.closeWorld();
            expect("world was closed early " + i, true, true);
        }
    }

    /**
     * The light follows a walking player and does not leave a trail
     */
    private void checkPlayer() throws Exception {
        // The client stops flying while it stands on the ground, so start in the air, otherwise the player falls a bit
        Game.teleport(70, GROUND + 20, 0);
        Thread.sleep(200);
        Game.teleport(70, GROUND + 2, 0);
        expect("player has nothing in the hand", true, Game.isHandEmpty());
        expectLight("player", 15, 70, GROUND + 3, 0);
        expectLight("5 blocks next to the player", 10, 75, GROUND + 3, 0);
        for (int i = 1; i <= 40; i++) {
            Game.teleport(70 + i * 0.5, GROUND + 2, 0);
            Thread.sleep(50);
        }
        expectLight("player after walking", 15, 90, GROUND + 3, 0);
        expectLight("5 blocks behind the player", 10, 85, GROUND + 3, 0);
        expectLight("dark where the player started", 0, 70, GROUND + 3, 0);

        // The client gets a chunk that was sent before the server calculated the light, and the light source right after it.
        // It matters if both are applied in the same frame, so try it several times
        int lost = 0;
        for (int i = 0; i < 40; i++) {
            Game.receiveOldChunk(90, GROUND + 3, 0);
            Thread.sleep(150);
            if (Game.getLight(true, 90, GROUND + 3, 0) != 15) {
                lost++;
            }
        }
        expect("old chunks that removed the light of the player", 0, lost);
        expectLight("player after an old chunk", 15, 90, GROUND + 3, 0);
        expectLight("5 blocks behind the player after an old chunk", 10, 85, GROUND + 3, 0);

        // The light source is in the next chunk, but it was removed between both chunks
        Game.receiveOldNeighbor(40, GROUND + 3, 0);
        Thread.sleep(500);
        expectLight("dark after an old chunk next to a removed light source", 0, 40, GROUND + 3, 0);
        expectLight("dark in the old chunk", 0, 40, GROUND + 3, -1);
    }

    /**
     * A painting lights up a closed room, and blocks in front of it behave as usual
     */
    private void checkPainting() throws Exception {
        int y = GROUND + 2;
        buildRoom(ROOM);
        expectLight("dark without painting", 0, ROOM, y, -9);

        Object painting = Game.spawnPainting(ROOM, y, -9);
        expectLight("painting", 15, ROOM, y, -9);
        expectLight("1 block next to the painting", 14, ROOM, y, -8);
        expectLight("5 blocks next to the painting", 10, ROOM, y, -4);
        expectLight("dark behind the wall", 0, ROOM, y, -11);
        expect("there is still air in the world", "air/air", Game.getBlock(false, ROOM, y, -9) + "/" + Game.getBlock(true, ROOM, y, -9));

        // Paintings fall down if they are covered for 5 seconds, so start with a new one
        Game.kill(painting);
        painting = Game.spawnPainting(ROOM, y, -9);
        expectLight("new painting", 15, ROOM, y, -9);
        Game.setBlock(ROOM, y, -9, "stone");
        expectLight("stone covers the light", 0, ROOM, y, -9);
        expectLight("stone covers the light, 1 block away", 0, ROOM, y, -8);
        Game.setBlock(ROOM, y, -9, "air");
        expectLight("light is back without the stone", 14, ROOM, y, -8);
        Game.setBlock(ROOM, y, -9, "torch");
        expectLight("painting is brighter than a torch", 15, ROOM, y, -9);
        Game.setBlock(ROOM, y, -9, "air");

        Game.kill(painting);
        expectLight("dark after breaking the painting", 0, ROOM, y, -9);
        expectLight("dark after breaking the painting, 5 blocks away", 0, ROOM, y, -4);
    }

    /**
     * The light follows a minecart
     */
    private void checkMinecart() throws Exception {
        Object cart = Game.spawnMinecart(ROOM - 4, GROUND, 5, false);
        expectLight("minecart", 15, ROOM - 4, GROUND, 5);
        for (int x = ROOM - 3; x <= ROOM + 4; x++) {
            Game.move(cart, x, GROUND, 5);
            Thread.sleep(60);
        }
        expectLight("minecart after moving", 15, ROOM + 4, GROUND, 5);
        expectLight("no trail behind the minecart", 7, ROOM - 4, GROUND, 5);
        Game.kill(cart);
        expectLight("dark after the minecart", 0, ROOM + 4, GROUND, 5);

        Object chest = Game.spawnMinecart(ROOM, GROUND, 5, true);
        expectLight("minecart with chest", 15, ROOM, GROUND, 5);
        Game.kill(chest);
        expectLight("dark after the minecart with chest", 0, ROOM, GROUND, 5);
    }

    /**
     * The client keeps the light even if it is too far away to know the entity
     */
    private void checkDistance() throws Exception {
        int y = GROUND + 2;
        Object painting = Game.spawnPainting(ROOM, y, -9);
        expectLight("painting before going away", 15, ROOM, y, -9);
        Game.teleport(ROOM + 170, y, 0);
        expect("client forgot the entity", true, waitFor(() -> !Game.isKnownByClient(painting)));
        expect("client still has the chunk", true, Game.isLoaded(true, ROOM, -9));
        // Without our own light sources on the client, this update would remove the light
        Game.updateLight(ROOM, y, -9);
        Thread.sleep(1000);
        expectLight("light of an unknown entity", 15, ROOM, y, -9);
        Game.kill(painting);
        expectLight("dark after breaking an unknown entity", 0, ROOM, y, -9);
    }

    /**
     * The light survives unloading and loading the chunk
     */
    private void checkChunkReload() throws Exception {
        // Far away from the spawn, as the chunks around it are never unloaded
        int room = 2000;
        int y = GROUND + 2;
        Game.teleport(room - 30, y, 0);
        waitFor(() -> Game.isLoaded(true, room, -9));
        buildRoom(room);
        Object painting = Game.spawnPainting(room, y, -9);
        expectLight("painting before unloading", 15, room, y, -9);

        Game.teleport(0, y, 0);
        expect("chunk was unloaded", true, waitFor(() -> !Game.isLoaded(false, room, -9) && !Game.isKnownByClient(painting)));
        Game.teleport(room - 30, y, 0);
        expect("chunk is back", true, waitFor(() -> Game.isLoaded(true, room, -9) && Game.countPaintings(room, y, -9) == 1));
        Thread.sleep(1000);
        Game.updateLight(room, y, -9);
        Thread.sleep(200);
        expectLight("painting after loading", 15, room, y, -9);
        expectLight("painting after loading, 5 blocks away", 10, room, y, -4);
    }

    /**
     * Another player leaves, and the chunk is unloaded at once because nobody else is there
     */
    private void checkLogout() throws Exception {
        int x = 4000;
        Object player = Game.joinFakePlayer(x, GROUND + 2, 0);
        expect("light of another player", true, waitFor(() -> Game.getOverworldLight(x, GROUND + 3, 0) == 15));
        Game.leaveFakePlayer(player);
        expect("chunk of the other player was unloaded", true, waitFor(() -> !Game.isLoaded(false, x, 0)));
        Game.loadChunk(x, 0);
        Thread.sleep(1000);
        expect("dark where the other player left", 0, Game.getOverworldLight(x, GROUND + 3, 0));
    }

    /**
     * Take pictures for the developer
     */
    private void takePictures() throws Exception {
        int y = GROUND + 2;
        Game.teleport(ROOM, GROUND, 60);
        waitFor(() -> Game.isLoaded(false, ROOM, 44) && Game.isLoaded(true, ROOM, 44));
        Object cart = Game.spawnMinecart(ROOM, GROUND, 44, false);
        expectLight("minecart for the picture", 15, ROOM, GROUND, 44);
        Thread.sleep(3000);
        Game.screenshot("1-minecart", false);
        Game.kill(cart);

        Object painting = Game.spawnPainting(ROOM, y, -9);
        Game.teleport(ROOM, GROUND, 9);
        expectLight("painting for the picture", 15, ROOM, y, -9);
        Thread.sleep(2000);
        Game.screenshot("2-painting", false);
        Game.teleport(ROOM, GROUND, -2);
        Thread.sleep(1000);
        Game.screenshot("3-player", true);
        Game.kill(painting);
    }

    /**
     * The light moves to the new player object after dying and after coming back from the end
     */
    private void checkRespawn() throws Exception {
        Game.teleport(100, GROUND + 2, 0);
        expectLight("player before dying", 15, 100, GROUND + 3, 0);
        Game.killPlayer();
        expect("player died", true, waitFor(Game::isPlayerDead));
        expectLight("dark where the player died", 0, 100, GROUND + 3, 0);
        Game.respawn();
        expect("player is back", true, waitFor(() -> !Game.isPlayerDead()));
        expectPlayerLight("player after respawning");

        // Here the new player replaces the old one within the same tick and has the same ID
        // The light thread has to hurry as the chunks are sent again immediately, so try it several times
        for (int i = 1; i <= 10; i++) {
            Game.teleport(100, GROUND + 2, 0);
            expectLight("player before coming back from the end " + i, 15, 100, GROUND + 3, 0);
            Game.returnFromEnd();
            expectPlayerLight("player after coming back from the end " + i);
            expectLight("dark where the player was before " + i, 0, 100, GROUND + 3, 0);
        }
    }

    /**
     * The player takes the light to another dimension and back
     */
    private void checkDimension() throws Exception {
        // The light and the chunks arrive at the same time, so try it several times
        for (int i = 1; i <= 8; i++) {
            Game.teleport(100, GROUND + 2, 0);
            expectLight("player before changing the dimension " + i, 15, 100, GROUND + 3, 0);
            Game.travel(true);
            expect("player is in the nether " + i, true, waitFor(() -> Game.isInNether(false) && Game.isInNether(true)));
            expectPlayerLight("player in the nether " + i);
            // The old dimension is only known by the server
            expect("dark in the old dimension " + i, true, waitFor(() -> Game.getOverworldLight(100, GROUND + 3, 0) == 0));

            Game.travel(false);
            expect("player is back in the overworld " + i, true, waitFor(() -> !Game.isInNether(false) && !Game.isInNether(true)));
            expectPlayerLight("player after coming back " + i);
        }
        Game.teleport(60, GROUND + 2, 0);
        expectLight("dark in the overworld after coming back", 0, 100, GROUND + 3, 0);
    }

    /**
     * The light of a painting is saved, but not the light of a player, as they could join again at any other place
     */
    private void checkLeaving() throws Exception {
        int y = GROUND + 2;
        Game.spawnPainting(ROOM, y, -9);
        Game.teleport(100, y, 0);
        expectLight("painting before leaving", 15, ROOM, y, -9);
        expectLight("player before leaving", 15, 100, GROUND + 3, 0);
        // Let Minecraft finish the chunks of the last dimension change first
        // It can hang forever if the world is closed before, even without this mod, see `KNOWN_ISSUES.md`
        Thread.sleep(2000);
        Game.closeWorld();
        expect("light of the painting in the save", 15, SavedLight.get(ROOM, y, -9));
        expect("light of the player in the save", 0, SavedLight.get(100, GROUND + 3, 0));

        Game.openWorld(false);
        Game.teleport(70, y, 0);
        expectLight("player after joining again", 15, 70, GROUND + 3, 0);
        Game.updateLight(ROOM, y, -9);
        expectLight("painting after joining again", 15, ROOM, y, -9);
        expectLight("dark where the player left", 0, 100, GROUND + 3, 0);
        Game.killPaintings(ROOM, y, -9);
        expectLight("dark after breaking the loaded painting", 0, ROOM, y, -9);
    }

    /**
     * Build a closed room with stone walls
     */
    private static void buildRoom(int x) throws Exception {
        Game.fill(x - 10, GROUND - 1, -10, x + 10, GROUND + 7, 10, "stone");
        Game.fill(x - 9, GROUND, -9, x + 9, GROUND + 6, 9, "air");
    }

    /**
     * Wait for a light level on both sides and add the result to the report
     */
    private void expectLight(String name, int level, int x, int y, int z) throws Exception {
        Callable<String> light = () -> Game.getLight(false, x, y, z) + "/" + Game.getLight(true, x, y, z);
        long start = System.currentTimeMillis();
        String first = light.call();
        waitFor(() -> light.call().equals(level + "/" + level));
        long time = System.currentTimeMillis() - start;
        // Show where the player is if the light changed again in the meantime
        if (!light.call().equals(level + "/" + level)) {
            report.add("INFO  the eyes of the player are at " + Arrays.toString(Game.getEyes()));
        }
        // The light should change at once, so show when it did not
        if (time > 1000) {
            report.add("INFO  " + time + " ms until the next light changed, it was " + first + " before");
        }
        expect(name, level + "/" + level, light.call());
    }

    /**
     * Check the light at the eyes of the player, wherever they are
     * <br>The player can still fall a little bit, so get the position each time
     */
    private void expectPlayerLight(String name) throws Exception {
        Callable<String> light = () -> {
            int[] eyes = Game.getEyes();
            return Game.getLight(false, eyes[0], eyes[1], eyes[2]) + "/" + Game.getLight(true, eyes[0], eyes[1], eyes[2]);
        };
        waitFor(() -> light.call().equals("15/15"));
        expect(name, "15/15", light.call());
    }

    /**
     * Add a result to the report
     */
    private void expect(String name, Object expected, Object actual) {
        boolean passed = expected.equals(actual);
        if (!passed) {
            failures++;
        }
        report.add((passed ? "PASS  " : "FAIL  ") + name + ": " + actual + (passed ? "" : ", expected " + expected));
        System.out.println("[SelfTest] " + report.get(report.size() - 1));
    }

    /**
     * Wait until the condition is true
     * @return false if it took too long
     */
    static boolean waitFor(Callable<Boolean> condition) throws Exception {
        long end = System.currentTimeMillis() + TIMEOUT;
        while (!condition.call()) {
            if (System.currentTimeMillis() > end) {
                return false;
            }
            Thread.sleep(50);
        }
        return true;
    }
}
