// `SelfTest.java`: Plays through all situations automatically and compares the light of the server and the client
package com.entitylight.selftest;

import com.entitylight.LightHolder;
import com.entitylight.LightTable;
import cpw.mods.fml.common.Loader;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiDownloadTerrain;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityMinecartChest;
import net.minecraft.entity.item.EntityMinecartEmpty;
import net.minecraft.entity.item.EntityPainting;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.play.client.C16PacketClientStatus;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.DamageSource;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.EmptyChunk;
import net.minecraft.world.chunk.NibbleArray;
import net.minecraft.world.chunk.storage.RegionFileCache;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.DataInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

final class SelfTest implements Runnable {
    private static final Logger LOGGER = LogManager.getLogger("SelfTest");

    // The name of the world
    private static final String WORLD = "selftest";

    // The mods that replace the light engine of Minecraft, to be sure that we test the right one
    private static final String ENGINES = "lumi " + Loader.isModLoaded("lumi") + ", archaicfix " + Loader.isModLoaded("archaicfix");

    // If the demo mod is there, then we test that one instead of the library
    static final boolean IS_DEMO = Loader.isModLoaded("entitylight_demo");

    // The longest time to wait for something, in milliseconds
    private static final long TIMEOUT = 20000;

    private final Minecraft client = Minecraft.getMinecraft();
    private final Queue<FutureTask<?>> serverActions = new ConcurrentLinkedQueue<>();
    private final List<String> report = new ArrayList<>();
    private int failures;

    /**
     * Run everything the test wants to do on the server, has to be called on the server thread
     */
    void runServerActions() {
        FutureTask<?> action;
        while ((action = serverActions.poll()) != null) {
            action.run();
        }
    }

    /**
     * Run all checks, write the report and close the game
     */
    @Override
    public void run() {
        try {
            report.add("INFO  light engine mods: " + ENGINES + ", demo " + IS_DEMO);
            openWorld(true);
            if (IS_DEMO) {
                checkDemoEntities();
                checkPlayerMoving();
                checkPlayerRespawn();
                checkPlayerDimension();
                checkPlayerLeaving();
                measureMoving();
            } else {
                checkLibrary();
            }
        } catch (Throwable e) {
            LOGGER.error("The test crashed", e);
            expect("test finished without an exception", "yes", e.toString());
        }

        report.add(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        for (String line : report) {
            LOGGER.info(line);
        }
        try {
            Files.write(new File(client.mcDataDir, "report.txt").toPath(), report, StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.error("Could not write the report", e);
        }
        client.shutdown();
    }

    /**
     * Run all checks that only need paintings and minecarts
     */
    private void checkLibrary() throws Exception {
        buildRoom(0);
        checkPainting();
        checkBlocks();
        checkPiston();
        checkLargePainting();
        checkSharedBlock();
        checkMovingEntity();
        checkDistance();
        checkChunkReload();
        checkMissingNeighbors();
        checkWorldReload();
        measure();
    }

    /**
     * All entities of the demo mod glow, they are too far away from each other to share their light
     */
    private void checkDemoEntities() throws Exception {
        teleport(100, 6, 0);
        expect("player has nothing in the hand", true, onServer(() -> player().getHeldItem() == null));
        expectLight("player", 15, 100, 7, 0);
        expectLight("5 blocks next to the player", 10, 105, 7, 0);

        onServer(() -> {
            fill(129, 4, -10, 131, 8, -10, Blocks.stone);
            world().spawnEntityInWorld(new EntityMinecartEmpty(world(), 130.5, 4.5, 40.5));
            world().spawnEntityInWorld(new EntityMinecartChest(world(), 130.5, 4.5, -50.5));
            return null;
        });
        spawnPainting(130, 6, -10, 0, "Kebab");
        expectLight("painting", 15, 130, 6, -9);
        expectLight("1 block next to the painting", 14, 130, 6, -8);
        expectLight("minecart", 15, 130, 4, 40);
        expectLight("1 block next to the minecart", 14, 131, 4, 40);
        expectLight("minecart with chest", 15, 130, 4, -51);

        // Pictures for the developer, the player is seen from behind
        teleport(130, 4, 60);
        screenshot("3-minecart");
        teleport(130, 4, -3);
        onClient(() -> client.gameSettings.thirdPersonView = 1);
        screenshot("4-player-and-painting");
        onClient(() -> client.gameSettings.thirdPersonView = 0);
    }

    /**
     * The light follows a walking player and does not leave a trail
     */
    private void checkPlayerMoving() throws Exception {
        teleport(70, 6, 0);
        expectLight("player before walking", 15, 70, 7, 0);
        for (int i = 1; i <= 40; i++) {
            teleport(70 + i * 0.5, 6, 0);
            Thread.sleep(50);
        }
        expectLight("player after walking", 15, 90, 7, 0);
        expectLight("5 blocks behind the player", 10, 85, 7, 0);
        expectLight("dark where the player started", 0, 70, 7, 0);
    }

    /**
     * The light moves to the new player object after dying and after coming back from the end
     */
    private void checkPlayerRespawn() throws Exception {
        teleport(100, 6, 0);
        expectLight("player before dying", 15, 100, 7, 0);
        onServer(() -> player().attackEntityFrom(DamageSource.outOfWorld, 1000));
        expect("player died", true, waitFor(() -> onClient(() -> client.thePlayer.getHealth() <= 0)));
        expectLight("dark where the player died", 0, 100, 7, 0);
        EntityPlayerMP dead = onServer(SelfTest::player);
        onClient(() -> {
            client.thePlayer.respawnPlayer();
            return null;
        });
        expect("player is back", true, waitFor(() -> onServer(() -> player() != dead)));
        hideScreen();
        expectPlayerLight("player after respawning");

        // Here the new player replaces the old one within the same tick and has the same ID
        teleport(100, 6, 0);
        expectLight("player before coming back from the end", 15, 100, 7, 0);
        onServer(() -> {
            player().playerConqueredTheEnd = true;
            player().playerNetServerHandler.processClientStatus(new C16PacketClientStatus(C16PacketClientStatus.EnumState.PERFORM_RESPAWN));
            return null;
        });
        hideScreen();
        expectPlayerLight("player after coming back from the end");
        expectLight("dark where the player was before", 0, 100, 7, 0);
    }

    /**
     * The player takes the light to another dimension and back
     */
    private void checkPlayerDimension() throws Exception {
        teleport(100, 6, 0);
        expectLight("player before changing the dimension", 15, 100, 7, 0);
        travel(-1);
        expectPlayerLight("player in the nether");
        expect("dark in the old dimension", true, waitFor(() -> onServer(() -> savedLight(world(), 100, 7, 0) == 0)));

        travel(0);
        expectPlayerLight("player after coming back");
        teleport(60, 6, 0);
        expectLight("dark in the overworld after coming back", 0, 100, 7, 0);
    }

    /**
     * The light of a player is not saved, as they could join again at any other place or never
     */
    private void checkPlayerLeaving() throws Exception {
        teleport(100, 6, 0);
        expectLight("player before leaving", 15, 100, 7, 0);
        closeWorld();
        expect("light of the painting in the save", 15, lightOnDisk(130, 6, -9));
        expect("light of the player in the save", 0, lightOnDisk(100, 7, 0));
        openWorld(false);
        expectLight("player after joining again", 15, 0, 7, 0);
        expectLight("painting after joining again", 15, 130, 6, -9);
        expectLight("dark where the player left", 0, 100, 7, 0);
    }

    /**
     * Measure the cost of moving a light source by one block in the open air, which is the most expensive place
     */
    private void measureMoving() throws Exception {
        Callable<Double> measurement = () -> {
            World world = player().worldObj;
            int rounds = 200;
            long start = 0;
            for (int i = 0; i < rounds; i++) {
                // The first half is only there to warm up
                if (i == rounds / 2) {
                    start = System.nanoTime();
                }
                table(world).set(60 + i % 2, 7, 0, 0);
                table(world).set(61 - i % 2, 7, 0, 15);
                table(world).update();
                savedLight(world, 60, 7, 0);
            }
            double time = (System.nanoTime() - start) / 1e6 / (rounds - rounds / 2);
            table(world).set(60, 7, 0, 0);
            table(world).set(61, 7, 0, 0);
            return time;
        };
        report.add(String.format("INFO  ms per block a player moves on the server: %.2f", onServer(measurement)));
    }

    /**
     * Go to another dimension
     */
    private void travel(int dimension) throws Exception {
        onServer(() -> {
            player().travelToDimension(dimension);
            return null;
        });
        expect("arrived in dimension " + dimension, true, waitFor(() -> onClient(() -> client.theWorld.provider.dimensionId == dimension &&
                !(client.currentScreen instanceof GuiDownloadTerrain))));
        hideScreen();
    }

    /**
     * Check the light at the eyes of the player, wherever they are
     * <br>The player can still fall a little bit, so get the position each time
     */
    private void expectPlayerLight(String name) throws Exception {
        Callable<String> light = () -> {
            int[] eyes = onServer(() -> new int[]{MathHelper.floor_double(player().posX),
                    MathHelper.floor_double(player().posY + player().getEyeHeight()), MathHelper.floor_double(player().posZ)});
            return onServer(() -> savedLight(player().worldObj, eyes[0], eyes[1], eyes[2])) + "/" +
                    onClient(() -> savedLight(client.theWorld, eyes[0], eyes[1], eyes[2]));
        };
        waitFor(() -> light.call().equals("15/15"));
        expect(name, "15/15", light.call());
    }

    /**
     * Read the light of a block directly from the save, the world has to be closed
     */
    private int lightOnDisk(int x, int y, int z) throws Exception {
        File directory = new File(client.mcDataDir, "saves/" + WORLD);
        try (DataInputStream input = RegionFileCache.getChunkInputStream(directory, x >> 4, z >> 4)) {
            NBTTagList sections = CompressedStreamTools.read(input).getCompoundTag("Level").getTagList("Sections", 10);
            for (int i = 0; i < sections.tagCount(); i++) {
                NBTTagCompound section = sections.getCompoundTagAt(i);
                if (section.getByte("Y") == y >> 4) {
                    return new NibbleArray(section.getByteArray("BlockLight"), 4).get(x & 15, y & 15, z & 15);
                }
            }
        }
        return 0;
    }

    /**
     * A single painting lights up the room on both sides, and everything is dark again without it
     */
    private void checkPainting() throws Exception {
        expectLight("dark without painting", 0, 0, 6, -9);
        double dark = screenshot("1-dark");

        Entity painting = spawnPainting(0, 6, -10, 0, "Kebab");
        expectLight("painting block", 15, 0, 6, -9);
        expectLight("1 block away", 14, 0, 6, -8);
        expectLight("5 blocks away", 10, 0, 6, -4);
        expectLight("around a corner of the grid", 9, 3, 6, -6);
        expectLight("behind the wall", 0, 0, 6, -11);
        expect("server block is still air", true, onServer(() -> world().isAirBlock(0, 6, -9)));
        expect("client block is still air", true, onClient(() -> client.theWorld.isAirBlock(0, 6, -9)));
        expect("too bright for monsters", true, onServer(() -> world().getBlockLightValue(0, 5, -8) > 7));
        double lit = screenshot("2-lit");
        expect("screenshot is brighter (" + Math.round(dark) + " -> " + Math.round(lit) + ")", true, lit > dark + 20);

        kill(painting);
        expectLight("dark after breaking the painting", 0, 0, 6, -9);
        expectLight("dark after breaking, 5 blocks away", 0, 0, 6, -4);
    }

    /**
     * Blocks in front of a painting behave as usual
     */
    private void checkBlocks() throws Exception {
        Entity painting = spawnPainting(0, 6, -10, 0, "Kebab");
        expectLight("painting before placing blocks", 15, 0, 6, -9);

        setBlock(0, 6, -9, Blocks.stone);
        expectLight("stone covers the light", 0, 0, 6, -9);
        expectLight("stone covers the light, 1 block away", 0, 0, 6, -8);
        setBlock(0, 6, -9, Blocks.air);
        expectLight("light is back without the stone", 15, 0, 6, -9);
        expectLight("light is back, 1 block away", 14, 0, 6, -8);

        setBlock(0, 6, -9, Blocks.torch);
        expectLight("painting is brighter than a torch", 15, 0, 6, -9);
        setBlock(0, 6, -9, Blocks.water);
        expectLight("painting shines through water", 15, 0, 6, -9);
        setBlock(0, 6, -9, Blocks.air);
        kill(painting);

        // Water could still flow, so clean up
        buildRoom(0);
        expectLight("dark after removing the blocks", 0, 0, 6, -9);
    }

    /**
     * A piston can push a block into the light source
     */
    private void checkPiston() throws Exception {
        Entity painting = spawnPainting(0, 6, -10, 0, "Kebab");
        expectLight("painting before the piston", 15, 0, 6, -9);
        onServer(() -> {
            // 5 means that it pushes towards +x
            world().setBlock(-2, 6, -9, Blocks.piston, 5, 3);
            world().setBlock(-1, 6, -9, Blocks.stone);
            return world().setBlock(-3, 6, -9, Blocks.redstone_block);
        });
        expect("piston pushed the stone", true, waitFor(() -> onServer(() -> world().getBlock(0, 6, -9) == Blocks.stone)));
        buildRoom(0);
        kill(painting);
        expectLight("dark after the piston", 0, 0, 6, -9);
    }

    /**
     * A painting with 4x4 blocks, half of it in another chunk
     */
    private void checkLargePainting() throws Exception {
        onServer(() -> {
            fill(10, 4, -10, 22, 11, -10, Blocks.stone);
            return null;
        });
        Entity painting = spawnPainting(15, 6, -10, 0, "Pointer");
        expectLight("large painting, lower corner", 15, 14, 5, -9);
        expectLight("large painting, upper corner in the next chunk", 15, 17, 8, -9);
        kill(painting);
        expectLight("dark after the large painting", 0, 14, 5, -9);
        expectLight("dark after the large painting, next chunk", 0, 17, 8, -9);
    }

    /**
     * Two paintings in a corner share one block, the light stays until both of them are gone
     */
    private void checkSharedBlock() throws Exception {
        Entity first = spawnPainting(-9, 6, -10, 0, "Kebab");
        Entity second = spawnPainting(-10, 6, -9, 3, "Kebab");
        expectLight("two paintings in one block", 15, -9, 6, -9);
        kill(first);
        Thread.sleep(500);
        expectLight("one of two paintings left", 15, -9, 6, -9);
        kill(second);
        expectLight("both paintings gone", 0, -9, 6, -9);
    }

    /**
     * The light follows a moving entity
     */
    private void checkMovingEntity() throws Exception {
        Entity cart = onServer(() -> {
            EntityMinecartEmpty entity = new EntityMinecartEmpty(world(), -4.5, 4.5, 0.5);
            world().spawnEntityInWorld(entity);
            return entity;
        });
        expectLight("minecart", SelfTestMod.MINECART_LEVEL, -5, 4, 0);
        for (int x = -4; x <= 4; x++) {
            double target = x + 0.5;
            onServer(() -> {
                cart.setPosition(target, 4.5, 0.5);
                return null;
            });
            Thread.sleep(60);
        }
        expectLight("minecart after moving", SelfTestMod.MINECART_LEVEL, 4, 4, 0);
        expectLight("no trail behind the minecart", SelfTestMod.MINECART_LEVEL - 9, -5, 4, 0);
        kill(cart);
        expectLight("dark after the minecart", 0, 4, 4, 0);
    }

    /**
     * The client keeps the light even if it is too far away to know the entity
     */
    private void checkDistance() throws Exception {
        Entity painting = spawnPainting(0, 6, -10, 0, "Kebab");
        expectLight("painting before going away", 15, 0, 6, -9);
        int id = painting.getEntityId();
        teleport(170, 6, 0);
        expect("client forgot the entity", true, waitFor(() -> onClient(() -> client.theWorld.getEntityByID(id) == null)));
        expect("client still has the chunk", true, onClient(() -> !(client.theWorld.getChunkFromBlockCoords(0, -9) instanceof EmptyChunk)));
        Thread.sleep(1000);
        // Without our own light sources on the client, this update would remove the light
        onClient(() -> client.theWorld.updateLightByType(EnumSkyBlock.Block, 0, 6, -9));
        expectLight("light of an unknown entity", 15, 0, 6, -9);

        // Breaking it has to work as well
        kill(painting);
        expectLight("dark after breaking an unknown entity", 0, 0, 6, -9);
        teleport(0, 6, 0);
    }

    /**
     * The light survives unloading and loading the chunk
     */
    private void checkChunkReload() throws Exception {
        // Far away from the spawn, as the chunks around it are never unloaded
        teleport(2000, 6, 0);
        waitFor(() -> onClient(() -> !(client.theWorld.getChunkFromBlockCoords(2000, -9) instanceof EmptyChunk)));
        buildRoom(2000);
        spawnPainting(2000, 6, -10, 0, "Kebab");
        expectLight("painting before unloading", 15, 2000, 6, -9);

        teleport(0, 6, 0);
        expect("chunk was unloaded", true, waitFor(() -> onServer(() -> !world().blockExists(2000, 6, -9))));
        teleport(2000, 6, 0);
        expect("chunk is back", true, waitFor(() -> onClient(() ->
                client.theWorld.getBlock(2000, 6, -10) == Blocks.stone && !client.theWorld.getEntitiesWithinAABB(EntityPainting.class,
                        client.thePlayer.boundingBox.expand(20, 20, 20)).isEmpty())));
        refresh(2000);
        expectLight("painting after loading", 15, 2000, 6, -9);
        expectLight("painting after loading, 5 blocks away", 10, 2000, 6, -4);
        teleport(0, 6, 0);
    }

    /**
     * Minecraft ignores light updates next to chunks that are not loaded, so they have to happen later
     */
    private void checkMissingNeighbors() throws Exception {
        int light = onServer(() -> {
            // Loading a single chunk, the ones around it are still missing
            world().getChunkFromBlockCoords(4008, 8);
            world().setBlock(4008, 6, 8, Blocks.stone);
            EntityPainting painting = new EntityPainting(world(), 4008, 6, 8, 0, "Kebab");
            world().spawnEntityInWorld(painting);
            return savedLight(world(), 4008, 6, 9);
        });
        expect("no light yet", 0, light);
        Thread.sleep(300);
        boolean waiting = onServer(() -> table(world()).getPendingCount() > 0 && savedLight(world(), 4008, 6, 9) == 0);
        report.add("INFO  update is waiting for the chunks around it: " + waiting);
        onServer(() -> {
            for (int x = -2; x <= 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    world().getChunkFromChunkCoords((4008 >> 4) + x, z);
                }
            }
            return null;
        });
        expect("light after the chunks around it are loaded", true,
                waitFor(() -> onServer(() -> savedLight(world(), 4008, 6, 9) == 15)));
    }

    /**
     * The light survives closing and opening the world
     */
    private void checkWorldReload() throws Exception {
        buildRoom(0);
        spawnPainting(0, 6, -10, 0, "Kebab");
        expectLight("painting before closing the world", 15, 0, 6, -9);
        closeWorld();
        openWorld(false);
        refresh(0);
        expectLight("painting after opening the world", 15, 0, 6, -9);
        expectLight("painting after opening the world, 5 blocks away", 10, 0, 6, -4);

        // Break the painting that was loaded, not the one we created
        onServer(() -> {
            for (Object entity : new ArrayList<Object>(world().loadedEntityList)) {
                if (entity instanceof EntityPainting) {
                    ((EntityPainting) entity).setDead();
                }
            }
            return null;
        });
        expectLight("dark after breaking the loaded painting", 0, 0, 6, -9);
    }

    /**
     * Measure the cost of asking for the light of a block, and of a whole light update
     * <br>The light sources are only stored but not applied, so the light engine has the same work in all cases
     */
    private void measure() throws Exception {
        report.add(onServer(() -> {
            WorldServer world = world();
            LightTable table = table(world);
            // What Forge does without our code, no light sources, light sources in this chunk
            double[] lookups = new double[3];
            // No light sources, light sources in all chunks of the room
            double[] updates = new double[2];
            int sum = 0;

            // The first rounds are only there to warm up
            for (int round = 0; round < 12; round++) {
                for (int kind = 0; kind < 3; kind++) {
                    storeSources(table, kind == 2 ? 15 : 0);
                    long start = System.nanoTime();
                    for (int i = 0; i < 1000000; i++) {
                        if (kind == 0) {
                            Block block = world.getBlock(i & 15, 6, 5);
                            sum += block != Blocks.air ? block.getLightValue(world, i & 15, 6, 5) : block.getLightValue();
                        } else {
                            sum += Blocks.air.getLightValue(world, i & 15, 6, 5);
                        }
                    }
                    lookups[kind] = (System.nanoTime() - start) / 1e6;
                }
                for (int kind = 0; kind < 2; kind++) {
                    storeSources(table, kind == 1 ? 15 : 0);
                    long start = System.nanoTime();
                    for (int i = 0; i < 100; i++) {
                        world.setBlock(5, 6, 0, i % 2 == 0 ? Blocks.glowstone : Blocks.air);
                        sum += savedLight(world, 5, 6, 1);
                    }
                    updates[kind] = (System.nanoTime() - start) / 1e5;
                }
            }
            storeSources(table, 0);
            return String.format("INFO  ns per lookup: Forge %.1f, no sources %.1f, sources in chunk %.1f; us per glowstone update: no sources %.0f, sources %.0f (%d)",
                    lookups[0], lookups[1], lookups[2], updates[0], updates[1], sum & 1);
        }));
    }

    /**
     * Store 16 light sources high above the room in each chunk, level 0 removes them
     */
    private static void storeSources(LightTable table, int level) {
        for (int i = 0; i < 16; i++) {
            for (int chunk = 0; chunk < 4; chunk++) {
                table.store((chunk & 1) * 16 - 16 + i, 200, (chunk >> 1) * 16 - 16, level);
            }
        }
    }

    /**
     * Open the test world and wait until the player is there
     */
    private void openWorld(boolean create) throws Exception {
        onClient(() -> {
            client.gameSettings.pauseOnLostFocus = false;
            client.gameSettings.hideGUI = true;
            client.gameSettings.renderDistanceChunks = 12;
            client.gameSettings.gammaSetting = 0;
            if (create) {
                client.getSaveLoader().flushCache();
                client.getSaveLoader().deleteWorldDirectory(WORLD);
            }
            client.launchIntegratedServer(WORLD, WORLD, create ? new WorldSettings(1, WorldSettings.GameType.CREATIVE, false, false, WorldType.FLAT) : null);
            return null;
        });
        if (!waitFor(() -> onClient(() -> client.thePlayer != null && client.currentScreen == null || client.currentScreen instanceof EmptyScreen))) {
            throw new IllegalStateException("The world did not open.");
        }
        hideScreen();
        onServer(() -> {
            world().getGameRules().setOrCreateGameRule("doMobSpawning", "false");
            world().getGameRules().setOrCreateGameRule("doDaylightCycle", "false");
            world().setWorldTime(18000);
            player().capabilities.isFlying = true;
            player().sendPlayerAbilities();
            return null;
        });
        teleport(0, 6, 0);
        waitFor(() -> onClient(() -> !(client.theWorld.getChunkFromBlockCoords(0, -9) instanceof EmptyChunk)));
    }

    /**
     * Close the current screen without catching the mouse
     */
    private void hideScreen() throws Exception {
        onClient(() -> {
            client.displayGuiScreen(new EmptyScreen());
            return null;
        });
    }

    /**
     * Close the world and wait for the server
     */
    private void closeWorld() throws Exception {
        MinecraftServer server = MinecraftServer.getServer();
        onClient(() -> {
            client.theWorld.sendQuittingDisconnectingPacket();
            client.loadWorld((WorldClient) null);
            client.displayGuiScreen(new GuiMainMenu());
            return null;
        });
        if (!waitFor(() -> server.isServerStopped() && client.theWorld == null)) {
            throw new IllegalStateException("The world did not close.");
        }
    }

    /**
     * Build a closed room with stone walls, this also removes everything inside of it
     */
    private void buildRoom(int centerX) throws Exception {
        onServer(() -> {
            fill(centerX - 10, 4, -10, centerX + 10, 11, 10, Blocks.stone);
            fill(centerX - 9, 4, -9, centerX + 9, 10, 9, Blocks.air);
            return null;
        });
    }

    /**
     * Fill a box, only changes blocks that are different
     */
    private void fill(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, Block block) {
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (world().getBlock(x, y, z) != block) {
                        world().setBlock(x, y, z, block);
                    }
                }
            }
        }
    }

    private void setBlock(int x, int y, int z, Block block) throws Exception {
        onServer(() -> world().setBlock(x, y, z, block));
    }

    /**
     * Hang a painting on a wall
     * @param direction 0 looks towards +z, 3 looks towards +x
     */
    private Entity spawnPainting(int x, int y, int z, int direction, String art) throws Exception {
        return onServer(() -> {
            EntityPainting painting = new EntityPainting(world(), x, y, z, direction, art);
            world().spawnEntityInWorld(painting);
            return painting;
        });
    }

    private void kill(Entity entity) throws Exception {
        onServer(() -> {
            entity.setDead();
            return null;
        });
    }

    private void teleport(double x, double y, double z) throws Exception {
        onServer(() -> {
            // Look at the wall with the painting
            player().playerNetServerHandler.setPlayerLocation(x + 0.5, y, z + 0.5, 180, 0);
            return null;
        });
    }

    /**
     * Calculate the light again on both sides, to make sure that we did not only see the saved light
     */
    private void refresh(int x) throws Exception {
        Thread.sleep(1000);
        onServer(() -> world().updateLightByType(EnumSkyBlock.Block, x, 6, -9));
        onClient(() -> client.theWorld.updateLightByType(EnumSkyBlock.Block, x, 6, -9));
        Thread.sleep(200);
    }

    /**
     * Take a screenshot
     * @return the average brightness of the wall on the left side of the painting, from 0 to 255
     */
    private double screenshot(String name) throws Exception {
        // Wait until the chunks are rendered again
        Thread.sleep(1500);
        onClient(() -> ScreenShotHelper.saveScreenshot(client.mcDataDir, name + ".png", client.displayWidth, client.displayHeight, client.getFramebuffer()));
        BufferedImage image = ImageIO.read(new File(client.mcDataDir, "screenshots/" + name + ".png"));
        // Leave out the painting itself, the item bar and messages, as they do not show the light of the room
        int minX = image.getWidth() * 38 / 100;
        int maxX = image.getWidth() * 47 / 100;
        int minY = image.getHeight() * 30 / 100;
        int maxY = image.getHeight() * 55 / 100;
        long sum = 0;
        for (int x = minX; x < maxX; x++) {
            for (int y = minY; y < maxY; y++) {
                int color = image.getRGB(x, y);
                sum += (color >> 16 & 255) + (color >> 8 & 255) + (color & 255);
            }
        }
        return sum / 3.0 / (maxX - minX) / (maxY - minY);
    }

    /**
     * Wait for a light level on both sides and add the result to the report
     */
    private void expectLight(String name, int level, int x, int y, int z) throws Exception {
        Callable<Integer> server = () -> onServer(() -> savedLight(player().worldObj, x, y, z));
        Callable<Integer> visible = () -> onClient(() -> savedLight(client.theWorld, x, y, z));
        waitFor(() -> server.call() == level && visible.call() == level);
        expect(name, level + "/" + level, server.call() + "/" + visible.call());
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
        LOGGER.info(report.get(report.size() - 1));
    }

    /**
     * Wait until the condition is true
     * @return false if it took too long
     */
    private static boolean waitFor(Callable<Boolean> condition) throws Exception {
        long end = System.currentTimeMillis() + TIMEOUT;
        while (!condition.call()) {
            if (System.currentTimeMillis() > end) {
                return false;
            }
            Thread.sleep(50);
        }
        return true;
    }

    private <T> T onServer(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        serverActions.add(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    private <T> T onClient(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        client.func_152344_a(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    /**
     * Get the light level that is really saved for a block
     * <br>Some light engines let the world return the light of the source before it was spread
     */
    private static int savedLight(World world, int x, int y, int z) {
        return world.getChunkFromBlockCoords(x, z).getSavedLightValue(EnumSkyBlock.Block, x & 15, y, z & 15);
    }

    private static LightTable table(World world) {
        return ((LightHolder) world).entitylight$getTable();
    }

    private static WorldServer world() {
        return MinecraftServer.getServer().worldServerForDimension(0);
    }

    private static EntityPlayerMP player() {
        return (EntityPlayerMP) MinecraftServer.getServer().getConfigurationManager().playerEntityList.get(0);
    }
}
