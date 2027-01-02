// `EntityLights.java`: The entry point for other mods, connects entity classes with their light
package com.entitylight.api;

import net.minecraft.world.entity.Entity;

import java.util.LinkedHashMap;
import java.util.Map;

public final class EntityLights {
    private static final Map<Class<? extends Entity>, LightProvider<?>> PROVIDERS = new LinkedHashMap<>();

    private EntityLights() {
    }

    /**
     * Let all entities of a class and its subclasses emit light
     * <br>Has to be called while the game is starting
     */
    public static <E extends Entity> void register(Class<E> type, LightProvider<? super E> provider) {
        if (type == null || provider == null) {
            throw new IllegalArgumentException("The entity class and the light provider must not be null.");
        }
        PROVIDERS.put(type, provider);
    }

    /**
     * Search for the provider of the given entity, the closest class wins
     * @return the provider if found, null if not
     */
    @SuppressWarnings("unchecked")
    public static LightProvider<Entity> find(Entity entity) {
        for (Class<?> type = entity.getClass(); type != null; type = type.getSuperclass()) {
            LightProvider<?> provider = PROVIDERS.get(type);
            // Found
            if (provider != null) {
                return (LightProvider<Entity>) provider;
            }
        }
        // Not found
        return null;
    }
}
