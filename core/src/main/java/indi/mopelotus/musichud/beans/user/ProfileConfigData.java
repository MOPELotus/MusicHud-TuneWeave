package indi.mopelotus.musichud.beans.user;

import indi.mopelotus.musichud.beans.api.IdlePlaySource;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import lombok.AccessLevel;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;

@Data
@NoArgsConstructor(access = AccessLevel.PUBLIC)
public class ProfileConfigData {
    Profile profile;
    Set<IdlePlaySource> idlePlaySources = ConcurrentHashMap.newKeySet();

    public void saveToConfig() {
        ClientConfig config = ClientConfig.getInstance();
        config.setClientAccountConfig(this);
        config.save();
    }

    /** The active account store owns the profile and its idle sources. */
    public static ProfileConfigData getInstance() {
        return ClientConfig.getInstance().getClientAccountConfig();
    }
}
