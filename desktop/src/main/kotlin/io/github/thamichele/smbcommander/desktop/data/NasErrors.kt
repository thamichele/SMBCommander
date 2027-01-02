// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * NasErrors.kt - errors of the NAS and of the PC, said in words for the user
 *
 * Turns exceptions into short Italian sentences; it never shows secrets.
 */
package io.github.thamichele.smbcommander.desktop.data

import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMBApiException
import io.github.thamichele.smbcommander.core.NasException
import java.nio.file.AccessDeniedException
import java.nio.file.FileSystemException

/**
 * readable() - an error of the NAS or of the PC, said in words
 *
 * Return: a short sentence for the user.
 */
fun Throwable.readable(): String = when (this) {
    is NasException -> message ?: "Errore del NAS"
    is SMBApiException -> when (status) {
        NtStatus.STATUS_ACCESS_DENIED -> "Permesso negato dal NAS"
        NtStatus.STATUS_OBJECT_NAME_COLLISION -> "Esiste già un elemento con questo nome"
        NtStatus.STATUS_SHARING_VIOLATION -> "Il file è in uso da un altro programma"
        NtStatus.STATUS_DISK_FULL -> "Spazio esaurito sul NAS"
        NtStatus.STATUS_BAD_NETWORK_NAME -> "Sul NAS non c'è una cartella condivisa con questo nome"
        NtStatus.STATUS_OBJECT_NAME_NOT_FOUND,
        NtStatus.STATUS_OBJECT_PATH_NOT_FOUND -> "Elemento non trovato sul NAS"
        else -> "Errore del NAS: $status"
    }
    is AccessDeniedException -> "Permesso negato sul PC: $file"
    is FileSystemException -> "Errore sul PC: $file ${reason.orEmpty()}".trim()
    else -> message ?: javaClass.simpleName
}

/**
 * isAccessDenied() - tells whether the NAS knows the user but forbids what was asked
 *
 * Return: false for every other error, a wrong password included.
 */
fun Throwable.isAccessDenied(): Boolean = this is SMBApiException && status == NtStatus.STATUS_ACCESS_DENIED
