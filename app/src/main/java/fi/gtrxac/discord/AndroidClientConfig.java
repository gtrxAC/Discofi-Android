package fi.gtrxac.discord;

import fi.gtrxac.discord.core.ClientConfig;

public class AndroidClientConfig extends ClientConfig {
    public int getAvatarDownloadSize() {
        return 64;
    }

    public int getEmojiDownloadSize() {
        return 64;
    }

    public int getGuildIconDownloadSize() {
        return 64;
    }

    public int getDmIconDownloadSize() {
        return 64;
    }
}