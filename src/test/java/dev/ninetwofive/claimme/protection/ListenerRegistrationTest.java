package dev.ninetwofive.claimme.protection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimme.listener.BlockProtectionListener;
import dev.ninetwofive.claimme.listener.ClaimNotificationListener;
import dev.ninetwofive.claimme.listener.EntityProtectionListener;
import dev.ninetwofive.claimme.listener.EnvironmentProtectionListener;
import dev.ninetwofive.claimme.listener.InteractProtectionListener;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.junit.jupiter.api.Test;

/**
 * Bukkit rejects a listener at enable time if a handler's event has no reachable static
 * {@code getHandlerList()}. This checks every handler the same way, without a server.
 */
class ListenerRegistrationTest {

    private static final List<Class<?>> LISTENERS = List.of(BlockProtectionListener.class,
            InteractProtectionListener.class, EntityProtectionListener.class, EnvironmentProtectionListener.class,
            ClaimNotificationListener.class);

    @Test
    void everyHandlerTakesOneRegistrableEvent() {
        int handlers = 0;
        for (Class<?> listener : LISTENERS) {
            for (Method method : listener.getDeclaredMethods()) {
                if (!method.isAnnotationPresent(EventHandler.class)) {
                    continue;
                }
                handlers++;
                assertEquals(1, method.getParameterCount(), method.toString());
                Class<?> type = method.getParameterTypes()[0];
                assertTrue(Event.class.isAssignableFrom(type), method + " does not take an event");
                assertTrue(hasHandlerList(type), method + ": " + type.getName() + " has no getHandlerList()");
                assertTrue(Modifier.isPublic(method.getModifiers()), method + " must be public");
            }
        }
        assertTrue(handlers >= 35, "expected the full protection suite, found " + handlers + " handlers");
    }

    private static boolean hasHandlerList(Class<?> type) {
        for (Class<?> current = type; current != null && Event.class.isAssignableFrom(current);
             current = current.getSuperclass()) {
            try {
                Method method = current.getDeclaredMethod("getHandlerList");
                if (Modifier.isStatic(method.getModifiers())) {
                    return true;
                }
            } catch (NoSuchMethodException ignored) {
                // Keep walking up, as Bukkit does.
            }
        }
        return false;
    }
}
