package com.gitwallaby.novelreader;

/** 「その処理はまだ必要か」(止めた・別の操作をした後なら false) */
interface Wanted {
    boolean still();
}
