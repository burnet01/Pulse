package dev.pulsemc.pulse;

import com.destroystokyo.paper.profile.PlayerProfile;
import io.papermc.paper.adventure.PaperAdventure;
import io.papermc.paper.event.player.PlayerServerFullCheckEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * Login events whose message is only converted from Minecraft's to the plugins' format when somebody reads it. The
 * conversion goes through a codec both ways and took up to a tenth of a join, mostly for messages nobody looked at.
 */
public final class LazyEvents {
    private LazyEvents() {}

    public static final class Join extends PlayerJoinEvent {
        private net.minecraft.network.chat.Component original;

        public Join(final Player player, final net.minecraft.network.chat.Component message) {
            super(player, (Component) null);
            this.original = message;
        }

        /** Whether no plugin read or changed the message. */
        public boolean untouched() {
            return this.original != null;
        }

        private void convert() {
            if (this.original != null) {
                super.joinMessage(PaperAdventure.asAdventure(this.original));
                this.original = null;
            }
        }

        @Override
        public Component joinMessage() {
            this.convert();
            return super.joinMessage();
        }

        @Override
        public void joinMessage(final Component message) {
            this.original = null;
            super.joinMessage(message);
        }

        @Override
        @Deprecated
        public String getJoinMessage() {
            this.convert();
            return super.getJoinMessage();
        }

        @Override
        @Deprecated
        public void setJoinMessage(final String message) {
            this.original = null;
            super.setJoinMessage(message);
        }

        @Override
        public String getEventName() {
            return "PlayerJoinEvent";
        }
    }

    public static final class FullCheck extends PlayerServerFullCheckEvent {
        private final net.minecraft.network.chat.Component original;
        private boolean replaced;

        public FullCheck(final PlayerProfile profile, final net.minecraft.network.chat.Component message, final boolean shouldKick) {
            super(profile, Component.empty(), shouldKick);
            this.original = message;
        }

        @Override
        public Component kickMessage() {
            return this.replaced ? super.kickMessage() : PaperAdventure.asAdventure(this.original);
        }

        @Override
        public void deny(final Component kickMessage) {
            this.replaced = true;
            super.deny(kickMessage);
        }

        @Override
        public String getEventName() {
            return "PlayerServerFullCheckEvent";
        }
    }
}
