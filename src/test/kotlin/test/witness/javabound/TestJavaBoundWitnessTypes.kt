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

package com.xemantic.kotlin.introspection.test.witness.javabound

import com.xemantic.kotlin.introspection.test.other.JavaPlatformBoxes

// a W bounded by a Java class annotating a type argument of its supertype, like the List<@NotNull String> of NotNullStringList,
// which no supertype of the class refers to, is given its bound, see #456
interface JavaAnnotatingBoundedMap<V, U, W : JavaPlatformBoxes.NotNullStringList> : Map<V, U>

interface TwoParameterMap<V, U> : Map<V, U>

fun <T : Comparable<T>> Map<List<T>, Set<T>>.listKeysOfSetValues() {}

// a type parameter of the extension bounded by such a class, which no type of the class takes, see #456
fun <T : Comparable<T>, A : JavaPlatformBoxes.NotNullStringList> Map<List<T>, Set<T>>.listKeysOfSetValuesTaking(list: A) {}
