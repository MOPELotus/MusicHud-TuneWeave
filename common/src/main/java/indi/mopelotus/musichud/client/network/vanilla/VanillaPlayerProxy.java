package indi.mopelotus.musichud.client.network.vanilla;

import com.google.common.cache.Cache;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.network.IPlayerClient;
import indi.mopelotus.musichud.platform.Environment;
import indi.mopelotus.musichud.utils.IClientDistUtil;
import lombok.Getter;
import lombok.SneakyThrows;
import net.minecraft.world.entity.player.Player;

import java.util.UUID;

public class VanillaPlayerProxy implements IPlayerClient {
    @Getter
    private final Player player;

    private static final Cache<Player, VanillaPlayerProxy> playerProxyCache = PlayerProxyCache.create();
    private final ClientType clientType;

    private VanillaPlayerProxy(Player player) {
        this.player = player;
        Environment.Side currentSide = MusicHud.getCurrentEnvironment().getSide();
        clientType = currentSide == Environment.Side.CLIENT && IClientDistUtil.getInstance().isLocalPlayer(player) ? ClientType.LOCAL : ClientType.REMOTE;
    }

    @SneakyThrows
    public static VanillaPlayerProxy ofPlayer(Player player) {
        return playerProxyCache.get(player, () -> new VanillaPlayerProxy(player));
    }

    @Override
    public UUID getUUID() {
        return player.getUUID();
    }

    @Override public Object connectionIdentity() { return player; }
    @Override public Object controlConnectionIdentity() {
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) return serverPlayer.connection;
        return clientType == ClientType.LOCAL ? IClientDistUtil.getInstance().localPlayerConnection(player) : player;
    }
    @Override public boolean canManageRadio() {
        if (clientType == ClientType.LOCAL) {
            var client = IClientDistUtil.getInstance();
            return client.inIntegratedServer() && client.isLocalPlayer(player);
        }
        if (!(player instanceof net.minecraft.server.level.ServerPlayer peer)) return false;
        var server = peer.level().getServer();
        if (server == null) return false;
        var profile = new net.minecraft.server.players.NameAndId(peer.getGameProfile());
        try {
            return server.submit(() -> server.isSingleplayerOwner(profile)
                    || server.getPlayerList().getOps().get(profile) != null)
                    .get(3, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException error) {
            return false;
        }
    }

    @Override public boolean isConnected() {
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) return serverPlayer.connection.isAcceptingMessages();
        return !player.isRemoved() && (clientType != ClientType.LOCAL || IClientDistUtil.getInstance().isLocalPlayer(player));
    }

    @Override
    public String getName() {
        return player.getName().getString();
    }

    @Override
    public ClientType getClientType() {
        return clientType;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof VanillaPlayerProxy vanillaPlayerProxy && player.getUUID().equals(vanillaPlayerProxy.getUUID());
    }

    @Override
    public int hashCode() {
        return getUUID().hashCode();
    }
}
