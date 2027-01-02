package it.tugaia56.oxydiantheme.utils;

import java.io.File;

/** Lo stesso sfondo video per la schermata di blocco: ha un video suo, fermo al centro (li' non ci sono pagine). */
public class VideoLockWallpaperService extends VideoWallpaperService {

    @Override
    File video() {
        return lockVideoFile(this);
    }

    @Override
    File previous() {
        return lockPreviousFile(this);
    }

    @Override
    boolean scrolls() {
        return false;
    }
}
