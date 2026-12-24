package indi.mopelotus.musichud.network.payloads.pushMessages.c2s;

import indi.mopelotus.musichud.interfaces.CommonRegister;
import indi.mopelotus.musichud.interfaces.RegisterMark;
import indi.mopelotus.musichud.network.ByteBufCodec;
import indi.mopelotus.musichud.network.Codecs;
import indi.mopelotus.musichud.network.INetworkRegister;
import indi.mopelotus.musichud.network.payloads.C2SPayload;
import indi.mopelotus.musichud.server.api.MusicPlayerServerService;
import indi.mopelotus.musichud.utils.ServerDataPacketVThreadExecutor;

import java.util.UUID;

public record ClientRemoveMusicFromQueueMessage(int index, long id, UUID queueUniqueID) implements C2SPayload {
    public static final ByteBufCodec<ClientRemoveMusicFromQueueMessage> CODEC = ByteBufCodec.composite(
            Codecs.INT,
            ClientRemoveMusicFromQueueMessage::index,
            Codecs.LONG,
            ClientRemoveMusicFromQueueMessage::id,
            Codecs.UUID,
            ClientRemoveMusicFromQueueMessage::queueUniqueID,
            ClientRemoveMusicFromQueueMessage::new
    );

    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        public void register() {
            INetworkRegister.getInstance().autoRegisterPayload(
                    ClientRemoveMusicFromQueueMessage.class, CODEC,
                    ServerDataPacketVThreadExecutor.executeOrdered((message, player) -> {
                        var result = MusicPlayerServerService.getInstance().removeMusicDetailFromQueue(
                                message.id, message.queueUniqueID, player.getUUID());
                        if (!result.message().isBlank()) indi.mopelotus.musichud.network.IServerNetworkService.getInstance()
                                .sendToPlayer(player, new indi.mopelotus.musichud.network.payloads.pushMessages.s2c.CommonNotificationMessage(
                                        indi.mopelotus.musichud.beans.music.actions.MessagedResult.fail(
                                                result.message().endsWith(".text.queueRemoveNotOwned")
                                                        ? "You can only remove music you added to the queue."
                                                        : "This music is no longer in the queue.", null)));
                    })
            );
        }
    }
}
