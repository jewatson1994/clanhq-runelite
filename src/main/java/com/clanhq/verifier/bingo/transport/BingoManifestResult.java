package com.clanhq.verifier.bingo.transport;

import com.clanhq.verifier.bingo.model.BingoManifest;
import java.util.Optional;

public final class BingoManifestResult
{
    private final BingoManifest manifest;
    private final String message;
    private final String siteUrl;
    private final boolean temporary;

    public BingoManifestResult(BingoManifest manifest, String message)
    {
        this(manifest, message, manifest == null ? null : manifest.getSiteUrl());
    }

    public BingoManifestResult(BingoManifest manifest, String message,
        String siteUrl)
    {
        this(manifest, message, siteUrl, false);
    }

    BingoManifestResult(BingoManifest manifest, String message,
        String siteUrl, boolean temporary)
    {
        this.manifest = manifest;
        this.message = message;
        this.temporary = temporary;
        this.siteUrl = siteUrl == null || siteUrl.trim().isEmpty()
            ? null : siteUrl.trim();
    }

    public boolean isTemporaryFailure()
    {
        return temporary;
    }

    public Optional<BingoManifest> getManifest()
    {
        return Optional.ofNullable(manifest);
    }

    public String getMessage()
    {
        return message;
    }

    public Optional<String> getSiteUrl()
    {
        return Optional.ofNullable(siteUrl);
    }
}
