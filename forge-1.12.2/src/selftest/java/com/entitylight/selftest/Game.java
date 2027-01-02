// `Game.java`: Everything the self-test does in the game, for Minecraft 1.12.2
package com.entitylight.selftest;

import com.entitylight.LightHolder;
import com.entitylight.LightMessage;
import com.entitylight.LightTable;
import com.entitylight.client.ClientLights;
import com.mojang.authlib.GameProfile;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiDownloadTerrain;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityMinecartChest;
import net.minecraft.entity.item.EntityMinecartEmpty;
import net.minecraft.entity.item.EntityPainting;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.CPacketClientStatus;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.DamageSource;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.GameType;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.NibbleArray;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.fml.common.FMLCommonHandler;

import java.io.DataInputStream;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

final class Game {
    // The name of the world
    static final String WORLD = "selftest";

    // The height of the first block above the ground
    static final int GROUND = 4;

    // Whether the world can be closed while chunks are still loading
    // Minecraft 1.12.2 can hang forever in this case, see `KNOWN_ISSUES.md`
    static final boolean CAN_LEAVE_EARLY = false;

    private static final Minecraft CLIENT = Minecraft.getMinecraft();
    private static MinecraftServer server;

    /**
     * Open the test world and wait until the player is there
     */
    static void openWorld(boolean create) throws Exception {
        onClient(() -> {
            CLIENT.gameSettings.pauseOnLostFocus = false;
            CLIENT.gameSettings.hideGUI = true;
            CLIENT.gameSettings.renderDistanceChunks = 12;
            CLIENT.gameSettings.gammaSetting = 0;
            CLIENT.gameSettings.tutorialStep = TutorialSteps.NONE;
            if (create) {
                CLIENT.getSaveLoader().flushCache();
                CLIENT.getSaveLoader().deleteWorldDirectory(WORLD);
            }
            CLIENT.launchIntegratedServer(WORLD, WORLD, create ? new WorldSettings(1, GameType.CREATIVE, false, false, WorldType.FLAT) : null);
            return null;
        });
        waitForWorld();
        server = CLIENT.getIntegratedServer();
        onServer(() -> {
            overworld().getGameRules().setOrCreateGameRule("doMobSpawning", "false");
            overworld().getGameRules().setOrCreateGameRule("doDaylightCycle", "false");
            overworld().setWorldTime(18000);
            return null;
        });
    }

    /**
     * Close the world and wait until everything is saved
     */
    static void closeWorld() throws Exception {
        onClient(() -> {
            CLIENT.world.sendQuittingDisconnectingPacket();
            // Wait until the server has noticed this and stops by itself
            // Otherwise Minecraft can wait forever for a task that the server never runs, see `KNOWN_ISSUES.md`
            SelfTest.waitFor(() -> !server.isServerRunning());
            CLIENT.loadWorld((WorldClient) null);
            CLIENT.displayGuiScreen(new GuiMainMenu());
            return null;
        });
        if (!SelfTest.waitFor(() -> server.isServerStopped() && CLIENT.world == null)) {
            throw new IllegalStateException("The world did not close.");
        }
    }

    /**
     * Close the game
     */
    static void exit() {
        CLIENT.shutdown();
    }

    /**
     * End the process at once, for the case that the game does not react anymore
     */
    static void kill() {
        // Forge does not allow other classes to end the process
        FMLCommonHandler.instance().exitJava(1, true);
    }

    /**
     * Wait until the client is in a world, and do not catch the mouse
     */
    private static void waitForWorld() throws Exception {
        if (!SelfTest.waitFor(() -> onClient(() -> CLIENT.player != null &&
                (CLIENT.currentScreen == null || CLIENT.currentScreen instanceof EmptyScreen)))) {
            throw new IllegalStateException("The world did not open.");
        }
        hideScreen();
    }

    /**
     * Close the current screen without catching the mouse
     */
    private static void hideScreen() throws Exception {
        onClient(() -> {
            CLIENT.displayGuiScreen(new EmptyScreen());
            return null;
        });
    }

    /**
     * Get the light level that is really saved for a block
     */
    static int getLight(boolean isClient, int x, int y, int z) throws Exception {
        return isClient ? onClient(() -> getLight(CLIENT.world, x, y, z)) : onServer(() -> getLight(player().world, x, y, z));
    }

    /**
     * Get the light level in the overworld on the server
     */
    static int getOverworldLight(int x, int y, int z) throws Exception {
        return onServer(() -> getLight(overworld(), x, y, z));
    }

    private static int getLight(World world, int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        return world.getChunk(pos).getLightFor(EnumSkyBlock.BLOCK, pos);
    }

    /**
     * Calculate the light again on both sides, to make sure that we do not only see the saved light
     */
    static void updateLight(int x, int y, int z) throws Exception {
        onServer(() -> overworld().checkLightFor(EnumSkyBlock.BLOCK, new BlockPos(x, y, z)));
        onClient(() -> CLIENT.world.checkLightFor(EnumSkyBlock.BLOCK, new BlockPos(x, y, z)));
    }

    /**
     * Let the client do the same as if it received a chunk without our light, and then a light source from the server
     */
    static void receiveOldChunk(int x, int y, int z) throws Exception {
        onClient(() -> {
            BlockPos pos = new BlockPos(x, y, z);
            CLIENT.world.getChunk(pos).getBlockStorageArray()[y >> 4].setBlockLight(new NibbleArray());
            ClientLights.receive(new LightMessage(CLIENT.world.provider.getDimension(), Collections.singletonMap(pos, 15)));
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
            NibbleArray light = new NibbleArray();
            // Each block is one level darker than the one before, and there is no light below the ground
            for (int i = 0; i < 4096; i++) {
                BlockPos block = new BlockPos((x >> 4 << 4) + (i & 15), (y >> 4 << 4) + (i >> 8), z - 16 + (i >> 4 & 15));
                if (block.getY() >= GROUND) {
                    light.set(i & 15, i >> 8, i >> 4 & 15, Math.max(0, 15 - (Math.abs(block.getX() - x) + Math.abs(block.getY() - y) + Math.abs(block.getZ() - z))));
                }
            }
            CLIENT.world.getChunk(pos.north()).getBlockStorageArray()[y >> 4].setBlockLight(light);
            ClientLights.receive(new LightMessage(CLIENT.world.provider.getDimension(), Collections.singletonMap(pos, 0)));
            return null;
        });
    }

    /**
     * Get the name of a block
     */
    static String getBlock(boolean isClient, int x, int y, int z) throws Exception {
        Callable<String> name = () -> (isClient ? CLIENT.world : overworld()).getBlockState(new BlockPos(x, y, z)).getBlock().getRegistryName().getPath();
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
            for (BlockPos pos : BlockPos.getAllInBox(minX, minY, minZ, maxX, maxY, maxZ)) {
                overworld().setBlockState(pos, Block.getBlockFromName(name).getDefaultState());
            }
            return null;
        });
    }

    /**
     * Check if a chunk is loaded
     */
    static boolean isLoaded(boolean isClient, int x, int z) throws Exception {
        BlockPos pos = new BlockPos(x, GROUND, z);
        return isClient ? onClient(() -> CLIENT.world.isBlockLoaded(pos, false)) : onServer(() -> overworld().isBlockLoaded(pos));
    }

    /**
     * Hang a small painting on the wall north of the given block
     */
    static Object spawnPainting(int x, int y, int z) throws Exception {
        return spawn(() -> new EntityPainting(overworld(), new BlockPos(x, y, z), EnumFacing.SOUTH, "Kebab"));
    }

    static Object spawnMinecart(int x, int y, int z, boolean hasChest) throws Exception {
        return spawn(() -> hasChest ? new EntityMinecartChest(overworld(), x + 0.5, y, z + 0.5) : new EntityMinecartEmpty(overworld(), x + 0.5, y, z + 0.5));
    }

    private static Object spawn(Callable<Entity> factory) throws Exception {
        return onServer(() -> {
            Entity entity = factory.call();
            overworld().spawnEntity(entity);
            return entity;
        });
    }

    static void move(Object entity, int x, int y, int z) throws Exception {
        onServer(() -> {
            ((Entity) entity).setPosition(x + 0.5, y, z + 0.5);
            return null;
        });
    }

    static void kill(Object entity) throws Exception {
        onServer(() -> {
            ((Entity) entity).setDead();
            return null;
        });
    }

    static boolean isKnownByClient(Object entity) throws Exception {
        return onClient(() -> CLIENT.world.getEntityByID(((Entity) entity).getEntityId()) != null);
    }

    static int countPaintings(int x, int y, int z) throws Exception {
        return onServer(() -> findPaintings(x, y, z).size());
    }

    static void killPaintings(int x, int y, int z) throws Exception {
        onServer(() -> {
            findPaintings(x, y, z).forEach(Entity::setDead);
            return null;
        });
    }

    private static List<EntityPainting> findPaintings(int x, int y, int z) {
        return overworld().getEntitiesWithinAABB(EntityPainting.class, new AxisAlignedBB(new BlockPos(x, y, z)).grow(2));
    }

    /**
     * Move the player, who always looks at the wall with the painting
     */
    static void teleport(double x, double y, double z) throws Exception {
        onServer(() -> {
            player().capabilities.isFlying = true;
            player().sendPlayerAbilities();
            player().connection.setPlayerLocation(x + 0.5, y, z + 0.5, 180, 0);
            return null;
        });
    }

    /**
     * Get the block in which the eyes of the player are
     */
    static int[] getEyes() throws Exception {
        return onServer(() -> new int[]{MathHelper.floor(player().posX), MathHelper.floor(player().posY + player().getEyeHeight()),
                MathHelper.floor(player().posZ)});
    }

    static boolean isHandEmpty() throws Exception {
        return onServer(() -> player().getHeldItemMainhand().isEmpty() && player().getHeldItemOffhand().isEmpty());
    }

    /**
     * Let a second player join, who has no client
     */
    static Object joinFakePlayer(int x, int y, int z) throws Exception {
        loadChunk(x, z);
        return spawn(() -> {
            FakePlayer player = new FakePlayer(overworld(), new GameProfile(UUID.randomUUID(), "Other"));
            player.setPosition(x + 0.5, y, z + 0.5);
            // Minecraft sends packets to every player, so throw them away
            player.connection = new NetHandlerPlayServer(server, new NetworkManager(EnumPacketDirection.SERVERBOUND), player) {
                @Override
                public void sendPacket(Packet<?> packet) {
                }
            };
            return player;
        });
    }

    /**
     * Do the same as Minecraft when a player leaves and nobody else is around
     */
    static void leaveFakePlayer(Object entity) throws Exception {
        FakePlayer player = (FakePlayer) entity;
        onServer(() -> {
            FMLCommonHandler.instance().firePlayerLoggedOut(player);
            overworld().removeEntity(player);
            unloadChunks(player.chunkCoordX, player.chunkCoordZ);
            return null;
        });

        // Anything that looks at the chunk stops the unloading, for example the light updates of Alfheim,
        // and Minecraft tries it again with each autosave. Do the same, but do not wait that long
        SelfTest.waitFor(() -> onServer(() -> {
            unloadChunks(player.chunkCoordX, player.chunkCoordZ);
            return overworld().getChunkProvider().loadedChunks.get(ChunkPos.asLong(player.chunkCoordX, player.chunkCoordZ)) == null;
        }));
    }

    /**
     * Helper to unload a chunk and the chunks around it
     */
    private static void unloadChunks(int chunkX, int chunkZ) {
        for (Chunk chunk : overworld().getChunkProvider().getLoadedChunks()) {
            if (Math.abs(chunk.x - chunkX) <= 2 && Math.abs(chunk.z - chunkZ) <= 2) {
                overworld().getChunkProvider().queueUnload(chunk);
            }
        }
    }

    /**
     * Load a chunk and the chunks around it
     */
    static void loadChunk(int x, int z) throws Exception {
        onServer(() -> {
            for (int i = -2; i <= 2; i++) {
                for (int j = -2; j <= 2; j++) {
                    overworld().getChunk((x >> 4) + i, (z >> 4) + j);
                }
            }
            return null;
        });
    }

    static void killPlayer() throws Exception {
        onServer(() -> player().attackEntityFrom(DamageSource.OUT_OF_WORLD, 1000));
    }

    static boolean isPlayerDead() throws Exception {
        return onClient(() -> CLIENT.player.getHealth() <= 0) || onServer(() -> player().getHealth() <= 0);
    }

    static void respawn() throws Exception {
        onClient(() -> {
            CLIENT.player.respawnPlayer();
            return null;
        });
    }

    /**
     * Let the player come back from the end, without going there first
     */
    static void returnFromEnd() throws Exception {
        onServer(() -> {
            player().queuedEndExit = true;
            player().connection.processClientStatus(new CPacketClientStatus(CPacketClientStatus.State.PERFORM_RESPAWN));
            return null;
        });
        hideScreen();
    }

    static void travel(boolean toNether) throws Exception {
        // Above the bedrock of the nether is only air
        onServer(() -> player().changeDimension(toNether ? -1 : 0,
                (world, entity, yaw) -> entity.setLocationAndAngles(0.5, toNether ? 130 : GROUND + 2, 0.5, 180, 0)));
        SelfTest.waitFor(() -> isInNether(true) == toNether && onClient(() -> !(CLIENT.currentScreen instanceof GuiDownloadTerrain)));
        hideScreen();
    }

    static boolean isInNether(boolean isClient) throws Exception {
        return isClient ? onClient(() -> CLIENT.world.provider.getDimension() == -1) : onServer(() -> player().world.provider.getDimension() == -1);
    }

    /**
     * Save a picture of the game
     */
    static void screenshot(String name, boolean isThirdPerson) throws Exception {
        onClient(() -> CLIENT.gameSettings.thirdPersonView = isThirdPerson ? 1 : 0);
        Thread.sleep(500);
        onClient(() -> ScreenShotHelper.saveScreenshot(CLIENT.gameDir, name + ".png", CLIENT.displayWidth, CLIENT.displayHeight, CLIENT.getFramebuffer()));
        onClient(() -> CLIENT.gameSettings.thirdPersonView = 0);
    }

    /**
     * Measure the cost of moving a light source by one block in the open air, which is the most expensive place
     * @return the time in milliseconds
     */
    static double measureMoving(int x, int y, int z) throws Exception {
        return onClient(() -> {
            LightTable table = ((LightHolder) CLIENT.world).entitylight$getTable();
            int rounds = 200;
            long start = 0;
            for (int i = 0; i < rounds; i++) {
                // The first half is only there to warm up
                if (i == rounds / 2) {
                    start = System.nanoTime();
                }
                table.set(new BlockPos(x + i % 2, y, z), 0);
                table.set(new BlockPos(x + 1 - i % 2, y, z), 15);
                table.update();
                getLight(CLIENT.world, x, y, z);
            }
            double time = (System.nanoTime() - start) / 1e6 / (rounds - rounds / 2);
            table.set(new BlockPos(x, y, z), 0);
            table.set(new BlockPos(x + 1, y, z), 0);
            return time;
        });
    }

    /**
     * Read the block light of a section from a saved chunk
     * @return the light of 4096 blocks with 4 bits each, null if the section does not exist
     */
    static byte[] readBlockLight(DataInputStream input, int sectionY) throws Exception {
        NBTTagList sections = CompressedStreamTools.read(input).getCompoundTag("Level").getTagList("Sections", 10);
        for (int i = 0; i < sections.tagCount(); i++) {
            NBTTagCompound section = sections.getCompoundTagAt(i);
            if (section.getByte("Y") == sectionY) {
                return section.getByteArray("BlockLight");
            }
        }
        return null;
    }

    private static <T> T onServer(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        server.addScheduledTask(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    private static <T> T onClient(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        CLIENT.addScheduledTask((Runnable) task);
        return task.get(60, TimeUnit.SECONDS);
    }

    private static WorldServer overworld() {
        return server.getWorld(0);
    }

    private static EntityPlayerMP player() {
        return server.getPlayerList().getPlayers().get(0);
    }
}
