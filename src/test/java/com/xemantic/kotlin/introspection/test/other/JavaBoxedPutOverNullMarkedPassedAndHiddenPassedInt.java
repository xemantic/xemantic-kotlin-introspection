/*
 * xemantic-kotlin-introspection - Kotlin API introspection of the classpath, rendering LLM-friendly signatures
 * Copyright (C) 2026  Kazimierz Pogoda / Xemantic
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.xemantic.kotlin.introspection.test.other;

import com.xemantic.kotlin.introspection.test.HiddenPassedIntGenericPut;
import com.xemantic.kotlin.introspection.test.NullMarkedPassedIntPut;

/**
 * Implements the hidden {@code put(t: T)} given {@code Int} by the Kotlin {@code NullMarkedPassedIntPut}
 * through the Java {@code JavaNullMarkedPassingHiddenPut} and the Kotlin {@code NullMarkedPassingKotlinPut} below it,
 * named first, and through the Kotlin {@code HiddenGenericPutPassing} only, a path shorter by one class,
 * by {@code put(Integer)}.
 */
public abstract class JavaBoxedPutOverNullMarkedPassedAndHiddenPassedInt implements NullMarkedPassedIntPut, HiddenPassedIntGenericPut {

    public String put(Integer t) {
        return "";
    }

}
