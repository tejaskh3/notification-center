package com.distractionmanager.manager.focus

import android.os.Bundle
import androidx.compose.runtime.saveable.Saver
import com.distractionmanager.domain.focus.FocusWindowKind
import com.distractionmanager.manager.storage.FocusSource
import java.time.DayOfWeek

internal val FocusDraftSaver =
    Saver<FocusDraft?, Bundle>(
        save = { draft ->
            draft?.let {
                Bundle().apply {
                    putLong("id", draft.id)
                    putString("name", draft.name)
                    putString("kind", draft.kind.name)
                    putStringArrayList("days", ArrayList(draft.days.map(DayOfWeek::name)))
                    putString("start", draft.start)
                    putString("end", draft.end)
                    putStringArrayList("packages", ArrayList(draft.sources.map(FocusSource::packageName)))
                    putIntArray("profiles", draft.sources.map(FocusSource::profileId).toIntArray())
                    putBoolean("enabled", draft.enabled)
                }
            }
        },
        restore = { state ->
            val packages = state.getStringArrayList("packages").orEmpty()
            val profiles = state.getIntArray("profiles") ?: intArrayOf()
            FocusDraft(
                id = state.getLong("id"),
                name = state.getString("name").orEmpty(),
                kind = state.getString("kind")?.let(FocusWindowKind::valueOf) ?: FocusWindowKind.HOLD,
                days =
                    state
                        .getStringArrayList("days")
                        .orEmpty()
                        .map(DayOfWeek::valueOf)
                        .toSet(),
                start = state.getString("start").orEmpty(),
                end = state.getString("end").orEmpty(),
                sources = packages.zip(profiles.asIterable(), ::FocusSource).toSet(),
                enabled = state.getBoolean("enabled"),
            )
        },
    )
