// `Game.java`: Everything the self-test does in the game, for Minecraft 1.20.1
package com.entitylight.selftest;

import com.entitylight.LightHolder;
import com.entitylight.LightTable;
import com.entitylight.client.ClientLights;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.Painting;
import net.minecraft.world.entity.decoration.PaintingVariants;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.portal.PortalInfo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ITeleporter;
import org.apache.commons.io.FileUtils;

import java.io.DataInputStream;
import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

final class Game {
    // The name of the world
    static final String WORLD = "selftest";

    // The height of the first block above the ground
    static final int GROUND = -60;

    // Whether the world can be closed while chunks are still loading
    static final boolean CAN_LEAVE_EARLY = true;

    private static final Minecraft CLIENT = Minecraft.getInstance();
    private static MinecraftServer server;

    /**
     * Open the test world and wait until the player is there
     */
    static void openWorld(boolean create) throws Exception {
        onClient(() -> {
            CLIENT.options.pauseOnLostFocus = false;
            CLIENT.options.hideGui = true;
            CLIENT.options.renderDistance().set(12);
            CLIENT.options.gamma().set(0.0);
            CLIENT.options.tutorialStep = TutorialSteps.NONE;
            if (create) {
                FileUtils.deleteDirectory(new File("saves", WORLD));
                createWorld();
            } else {
                CLIENT.createWorldOpenFlows().loadLevel(new TitleScreen(), WORLD);
            }
            return null;
        });
        waitForWorld();
        server = CLIENT.getSingleplayerServer();
        onServer(() -> {
            server.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
            server.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
            overworld().setDayTime(18000);
            return null;
        });
    }

    /**
     * Create a flat world without structures
     */
    private static void createWorld() {
        LevelSettings settings = new LevelSettings(WORLD, GameType.CREATIVE, false, Difficulty.NORMAL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        CLIENT.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(1, false, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
    }

    /**
     * Close the world and wait until everything is saved
     */
    static void closeWorld() throws Exception {
        onClient(() -> {
            CLIENT.level.disconnect();
            CLIENT.clearLevel(new GenericDirtMessageScreen(Component.empty()));
            CLIENT.setScreen(new TitleScreen());
            return null;
        });
        if (!SelfTest.waitFor(() -> server.isShutdown() && CLIENT.level == null)) {
            throw new IllegalStateException("The world did not close.");
        }
    }

    /**
     * Close the game
     */
    static void exit() {
        CLIENT.stop();
    }

    /**
     * End the process at once, for the case that the game does not react anymore
     */
    static void kill() {
        Runtime.getRuntime().halt(1);
    }

    /**
     * Wait until the client is in a world, and do not catch the mouse
     */
    private static void waitForWorld() throws Exception {
        if (!SelfTest.waitFor(() -> onClient(() -> CLIENT.player != null && (CLIENT.screen == null || CLIENT.screen instanceof EmptyScreen)))) {
            throw new IllegalStateException("The world did not open.");
        }
        hideScreen();
    }

    /**
     * Close the current screen without catching the mouse
     */
    private static void hideScreen() throws Exception {
        onClient(() -> {
            CLIENT.setScreen(new EmptyScreen());
            return null;
        });
    }

    /**
     * Get the light level that is really saved for a block
     */
    static int getLight(boolean isClient, int x, int y, int z) throws Exception {
        return isClient ? onClient(() -> getLight(CLIENT.level, x, y, z)) : onServer(() -> getLight(player().level(), x, y, z));
    }

    /**
     * Get the light level in the overworld on the server
     */
    static int getOverworldLight(int x, int y, int z) throws Exception {
        return onServer(() -> getLight(overworld(), x, y, z));
    }

    private static int getLight(Level level, int x, int y, int z) {
        DataLayer light = level.getChunkSource().getLightEngine().getLayerListener(LightLayer.BLOCK)
                .getDataLayerData(SectionPos.of(new BlockPos(x, y, z)));
        return light == null ? 0 : light.get(x & 15, y & 15, z & 15);
    }

    /**
     * Calculate the light again on both sides, to make sure that we do not only see the saved light
     */
    static void updateLight(int x, int y, int z) throws Exception {
        onServer(() -> {
            overworld().getChunkSource().getLightEngine().checkBlock(new BlockPos(x, y, z));
            return null;
        });
        onClient(() -> {
            CLIENT.level.getChunkSource().getLightEngine().checkBlock(new BlockPos(x, y, z));
            return null;
        });
    }

    /**
     * Let the client do the same as if it received a chunk without our light, and then a light source from the server
     */
    static void receiveOldChunk(int x, int y, int z) throws Exception {
        onClient(() -> {
            BlockPos pos = new BlockPos(x, y, z);
            queueLight(pos, new DataLayer());
            ClientLights.receive(Collections.singletonMap(pos, 15));
            return null;
        });
    }

    /**
     * The client gets a chunk with the light of a source in the chunk next to it, but this source is already gone
     * <br>The block has to be at the northern border of its chunk
     */
    static void receiveOldNeighbor(int x, int y, int z) throws Exception {
        onClient(() -> {
            BlockPos pos = new BlockPos(x, y, z);
            DataLayer light = new DataLayer();
            // Each block is one level darker than the one before, and there is no light below the ground
            for (int i = 0; i < 4096; i++) {
                BlockPos block = new BlockPos((x >> 4 << 4) + (i & 15), (y >> 4 << 4) + (i >> 8), z - 16 + (i >> 4 & 15));
                if (block.getY() >= GROUND) {
                    light.set(i & 15, i >> 8, i >> 4 & 15, Math.max(0, 15 - block.distManhattan(pos)));
                }
            }
            queueLight(pos.north(), light);
            ClientLights.receive(Collections.singletonMap(pos, 0));
            return null;
        });
    }

    /**
     * Helper to replace the light of a section on the client, in the same way as Minecraft does for a new chunk
     */
    private static void queueLight(BlockPos pos, DataLayer light) {
        CLIENT.level.queueLightUpdate(() -> CLIENT.level.getChunkSource().getLightEngine().queueSectionData(LightLayer.BLOCK, SectionPos.of(pos), light));
    }

    /**
     * Get the name of a block
     */
    static String getBlock(boolean isClient, int x, int y, int z) throws Exception {
        Callable<String> name = () -> BuiltInRegistries.BLOCK.getKey((isClient ? CLIENT.level : overworld()).getBlockState(new BlockPos(x, y, z)).getBlock()).getPath();
        return isClient ? onClient(name) : onServer(name);
    }

    static void setBlock(int x, int y, int z, String name) throws Exception {
        fill(x, y, z, x, y, z, name);
    }

    /**
     * Fill a box with blocks
     */
    static void fill(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, String name) throws Exception {
        onServer(() -> {
            for (BlockPos pos : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
                overworld().setBlockAndUpdate(pos, BuiltInRegistries.BLOCK.get(new ResourceLocation(name)).defaultBlockState());
            }
            return null;
        });
    }

    /**
     * Check if a chunk is loaded
     */
    static boolean isLoaded(boolean isClient, int x, int z) throws Exception {
        return isClient ? onClient(() -> CLIENT.level.getChunkSource().hasChunk(x >> 4, z >> 4)) :
                onServer(() -> overworld().getChunkSource().hasChunk(x >> 4, z >> 4));
    }

    static void loadChunk(int x, int z) throws Exception {
        onServer(() -> overworld().setChunkForced(x >> 4, z >> 4, true));
    }

    /**
     * Hang a small painting on the wall north of the given block
     */
    static Object spawnPainting(int x, int y, int z) throws Exception {
        return spawn(() -> new Painting(overworld(), new BlockPos(x, y, z), Direction.SOUTH,
                BuiltInRegistries.PAINTING_VARIANT.getHolderOrThrow(PaintingVariants.KEBAB)));
    }

    static Object spawnMinecart(int x, int y, int z, boolean hasChest) throws Exception {
        return spawn(() -> hasChest ? new MinecartChest(overworld(), x + 0.5, y, z + 0.5) : new Minecart(overworld(), x + 0.5, y, z + 0.5));
    }

    private static Object spawn(Callable<Entity> factory) throws Exception {
        return onServer(() -> {
            Entity entity = factory.call();
            overworld().addFreshEntity(entity);
            return entity;
        });
    }

    static void move(Object entity, int x, int y, int z) throws Exception {
        onServer(() -> {
            ((Entity) entity).setPos(x + 0.5, y, z + 0.5);
            return null;
        });
    }

    static void kill(Object entity) throws Exception {
        onServer(() -> {
            ((Entity) entity).discard();
            return null;
        });
    }

    static boolean isKnownByClient(Object entity) throws Exception {
        return onClient(() -> CLIENT.level.getEntity(((Entity) entity).getId()) != null);
    }

    static int countPaintings(int x, int y, int z) throws Exception {
        return onServer(() -> findPaintings(x, y, z).size());
    }

    static void killPaintings(int x, int y, int z) throws Exception {
        onServer(() -> {
            findPaintings(x, y, z).forEach(Entity::discard);
            return null;
        });
    }

    private static List<Painting> findPaintings(int x, int y, int z) {
        return overworld().getEntitiesOfClass(Painting.class, new AABB(new BlockPos(x, y, z)).inflate(2));
    }

    /**
     * Move the player, who always looks at the wall with the painting
     */
    static void teleport(double x, double y, double z) throws Exception {
        onServer(() -> {
            player().getAbilities().flying = true;
            player().onUpdateAbilities();
            player().connection.teleport(x + 0.5, y, z + 0.5, 180, 0);
            return null;
        });
    }

    /**
     * Get the block in which the eyes of the player are
     */
    static int[] getEyes() throws Exception {
        return onServer(() -> new int[]{Mth.floor(player().getX()), Mth.floor(player().getEyeY()), Mth.floor(player().getZ())});
    }

    static boolean isHandEmpty() throws Exception {
        return onServer(() -> player().getMainHandItem().isEmpty() && player().getOffhandItem().isEmpty());
    }

    /**
     * Let a second player join, who has no client
     */
    static Object joinFakePlayer(int x, int y, int z) throws Exception {
        return onServer(() -> {
            FakePlayer player = new FakePlayer(overworld(), new GameProfile(UUID.randomUUID(), "Other"));
            player.setPos(x + 0.5, y, z + 0.5);
            overworld().addNewPlayer(player);
            return player;
        });
    }

    static void leaveFakePlayer(Object player) throws Exception {
        onServer(() -> {
            overworld().removePlayerImmediately((ServerPlayer) player, Entity.RemovalReason.UNLOADED_WITH_PLAYER);
            return null;
        });
    }

    static void killPlayer() throws Exception {
        onServer(() -> player().hurt(player().damageSources().genericKill(), 1000));
    }

    static boolean isPlayerDead() throws Exception {
        return onClient(() -> CLIENT.player.getHealth() <= 0) || onServer(() -> player().getHealth() <= 0);
    }

    static void respawn() throws Exception {
        onClient(() -> {
            CLIENT.player.respawn();
            return null;
        });
        SelfTest.waitFor(() -> !isPlayerDead());
        hideScreen();
    }

    /**
     * Let the player come back from the end, without going there first
     */
    static void returnFromEnd() throws Exception {
        onServer(() -> {
            player().wonGame = true;
            player().connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            return null;
        });
        waitForTerrain();
    }

    static void travel(boolean toNether) throws Exception {
        onServer(() -> player().changeDimension(server.getLevel(toNether ? Level.NETHER : Level.OVERWORLD), new ITeleporter() {
            /**
             * Go to a place without blocks, above the bedrock of the nether is only air
             */
            @Override
            public PortalInfo getPortalInfo(Entity entity, ServerLevel level, Function<ServerLevel, PortalInfo> defaultInfo) {
                return new PortalInfo(new Vec3(0.5, toNether ? 130 : GROUND + 2, 0.5), Vec3.ZERO, 180, 0);
            }
        }));
        SelfTest.waitFor(() -> isInNether(true) == toNether);
        waitForTerrain();
    }

    /**
     * Wait until the client has received the chunks of the new world
     */
    private static void waitForTerrain() throws Exception {
        Thread.sleep(200);
        SelfTest.waitFor(() -> onClient(() -> !(CLIENT.screen instanceof ReceivingLevelScreen)));
        hideScreen();
    }

    static boolean isInNether(boolean isClient) throws Exception {
        return isClient ? onClient(() -> CLIENT.level.dimension() == Level.NETHER) : onServer(() -> player().level().dimension() == Level.NETHER);
    }

    /**
     * Save a picture of the game
     */
    static void screenshot(String name, boolean isThirdPerson) throws Exception {
        onClient(() -> {
            CLIENT.options.setCameraType(isThirdPerson ? CameraType.THIRD_PERSON_BACK : CameraType.FIRST_PERSON);
            return null;
        });
        Thread.sleep(500);
        onClient(() -> {
            Screenshot.grab(CLIENT.gameDirectory, name + ".png", CLIENT.getMainRenderTarget(), message -> { });
            CLIENT.options.setCameraType(CameraType.FIRST_PERSON);
            return null;
        });
    }

    /**
     * Measure the cost of moving a light source by one block in the open air, which is the most expensive place
     * @return the time in milliseconds
     */
    static double measureMoving(int x, int y, int z) throws Exception {
        return onClient(() -> {
            LightTable table = ((LightHolder) CLIENT.level).entitylight$getTable();
            int rounds = 200;
            long start = 0;
            for (int i = 0; i < rounds; i++) {
                // The first half is only there to warm up
                if (i == rounds / 2) {
                    start = System.nanoTime();
                }
                move(table, new BlockPos(x + i % 2, y, z), new BlockPos(x + 1 - i % 2, y, z), 15);
            }
            double time = (System.nanoTime() - start) / 1e6 / (rounds - rounds / 2);
            move(table, new BlockPos(x, y, z), new BlockPos(x + 1, y, z), 0);
            return time;
        });
    }

    /**
     * Helper to move a light source and calculate the light immediately
     */
    private static void move(LightTable table, BlockPos from, BlockPos to, int level) {
        table.set(from, 0);
        table.set(to, level);
        table.update(from);
        table.update(to);
        CLIENT.level.getChunkSource().getLightEngine().runLightUpdates();
    }

    /**
     * Read the block light of a section from a saved chunk
     * @return the light of 4096 blocks with 4 bits each, null if the section does not exist
     */
    static byte[] readBlockLight(DataInputStream input, int sectionY) throws Exception {
        ListTag sections = NbtIo.read(input).getList("sections", 10);
        for (int i = 0; i < sections.size(); i++) {
            CompoundTag section = sections.getCompound(i);
            if (section.getByte("Y") == sectionY) {
                return section.getByteArray("BlockLight");
            }
        }
        return null;
    }

    private static <T> T onServer(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        server.execute(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    private static <T> T onClient(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        CLIENT.execute(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    private static ServerLevel overworld() {
        return server.overworld();
    }

    private static ServerPlayer player() {
        return server.getPlayerList().getPlayers().get(0);
    }
}
