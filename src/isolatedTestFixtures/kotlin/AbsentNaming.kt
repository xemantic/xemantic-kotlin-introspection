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

package com.xemantic.kotlin.introspection.isolated

// the class missing from the classpath an extension names is told by the generic signature of its own method of the facade, see #386:
// of the JVM name of an @JvmName one, and of the getter of an extension property,
// and, of a facade relocated by shading together with Absent, which does not rewrite the descriptors of the metadata,
// of the one of the two methods of the same name and number of parameters whose descriptor is the same but for the relocated names, see #411

interface AbsentNamingKeyMap<V, W> : Map<V, W>

@JvmName("absentBoundedJvmNamedComparables")
fun <T : Comparable<T>, A : Absent> Map<T, T>.absentNamedSameComparables(absent: A) {}

val <T : Comparable<T>, A : Absent> Map<T, A>.absentBoundedKeyComparables: Int get() = 0

fun <T : Comparable<T>, A : Absent> Map<T, T>.absentOverloadedSameComparables(absent: A) {}

fun <T : Comparable<T>> Map<T, T>.absentOverloadedSameComparables(name: String) {}
