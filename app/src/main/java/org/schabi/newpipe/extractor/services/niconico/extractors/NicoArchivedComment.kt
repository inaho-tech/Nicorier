package org.schabi.newpipe.extractor.services.niconico.extractors

import com.grack.nanojson.JsonObject

/** Reuses the extractor's VOD comment parser for paged requests. */
internal class NicoArchivedComment(comment: JsonObject, videoUrl: String) :
    NiconicoBulletCommentsInfoItemExtractor(comment, videoUrl, 0L, false)
