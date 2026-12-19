package net.buildtheearth.buildteamtools.modules.network.model;

import net.buildtheearth.buildteamtools.i18n.Translations;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import net.kyori.adventure.translation.Translator;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PermissionsTest {

    private Translator translations;

    @BeforeEach
    void setUp() {
        translations = Translations.createStoreForTesting(PermissionsTest.class.getClassLoader());
        GlobalTranslator.translator().addSource(translations);
    }

    @AfterEach
    void tearDown() {
        GlobalTranslator.translator().removeSource(translations);
    }

    private CommandSender sender(boolean allowed, List<Component> messages) {
        return (CommandSender) Proxy.newProxyInstance(CommandSender.class.getClassLoader(),
                new Class<?>[]{CommandSender.class}, (proxy, method, args) -> {
                    if (method.getName().equals("hasPermission"))
                        return allowed;
                    if (method.getName().equals("sendMessage")) {
                        for (Object arg : args)
                            if (arg instanceof Component component)
                                messages.add(component);
                        return null;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    @Test
    void permissionCheckUsesTheExistingDenialMessageAndAcceptsAnyCommandSender() {
        List<Component> messages = new ArrayList<>();
        assertTrue(Permissions.checkPermission(sender(true, messages), Permissions.RAIL_TYPE_EDIT));
        assertTrue(messages.isEmpty());
        assertFalse(Permissions.checkPermission(sender(false, messages), Permissions.RAIL_TYPE_EDIT));
        assertEquals(1, messages.size());
        String denial = PlainTextComponentSerializer.plainText().serialize(
                GlobalTranslator.render(messages.getFirst(), Locale.US));
        assertTrue(denial.contains(Permissions.RAIL_TYPE_EDIT));
        assertTrue(denial.contains("You don't have permission to execute this command."));
    }

    @Test
    void everyPermissionConstantBelongsToAPermissionPack() throws Exception {
        Set<String> declaredPermissions = new HashSet<>();
        Arrays.stream(Permissions.class.getDeclaredFields())
                .filter(field -> field.getType() == String.class)
                .forEach(field -> {
                    try {
                        declaredPermissions.add((String) field.get(null));
                    } catch (IllegalAccessException e) {
                        throw new AssertionError(e);
                    }
                });

        Set<String> packedPermissions = new HashSet<>();
        Set<String> adminPackPermissions = new HashSet<>();
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("plugin.yml")) {
            assertNotNull(input, "plugin.yml must be available on the test classpath");
            YamlConfiguration plugin = new YamlConfiguration();
            plugin.options().pathSeparator('/');
            plugin.load(new InputStreamReader(input, StandardCharsets.UTF_8));
            ConfigurationSection permissions = plugin.getConfigurationSection("permissions");
            assertNotNull(permissions);

            for (String pack : List.of("btt.permpack.visitor", "btt.permpack.builder", "btt.permpack.admin")) {
                ConfigurationSection children = permissions.getConfigurationSection(pack + "/children");
                assertNotNull(children, pack + " must define children");
                packedPermissions.addAll(children.getKeys(false));
                if (pack.equals("btt.permpack.admin")) {
                    adminPackPermissions.addAll(children.getKeys(false));
                }
            }
        }

        assertEquals(declaredPermissions, packedPermissions,
                "Every permission constant must appear in exactly one of the configured permission packs");
        assertTrue(adminPackPermissions.contains(Permissions.WARP_MIGRATE),
                "Warp migration must belong to the admin permission pack");
    }
}
