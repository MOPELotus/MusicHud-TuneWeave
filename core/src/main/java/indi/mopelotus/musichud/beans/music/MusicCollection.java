package indi.mopelotus.musichud.beans.music;

import indi.mopelotus.musichud.utils.collections.ObservableSequencedSet;

public interface MusicCollection extends IdentifiedBeans {
    long getId();
    String getName();
    String getNameI18nKey();
    String getImageThumbnailUrl(int size);

    static String thumbnailUrl(String source, int size) {
        // Every view shares the source artwork. The client derives thumbnails from decoded pixels.
        return source == null ? "" : source;
    }
    int getMusicTrackCount();
    PusherInfo getPusherInfo();
    ObservableSequencedSet<MusicDetail> getMusicDetails();
    MusicCollection copyWithPusherInfo(PusherInfo pusherInfo);

    boolean equalsLoose(Object obj);
}
