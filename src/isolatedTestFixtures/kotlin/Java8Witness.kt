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

// tests put these next to the Java classes compiled for Java 8, whose nested classes call their private constructors
// through a synthetic constructor javac adds, which is not private, see #411:
// no type but Nothing makes a Java8PrivatelyConstructedKeyMap a Map<T, T> of T : Comparable<T>, like absentSameComparables needs,
// while abstract class Y : Java8PrivatelyConstructedWithOpenSubclass.Open(), Comparable<Y> does

interface Java8PrivatelyConstructedKeyMap<V : Java8PrivatelyConstructed> : Map<V, V>

interface Java8PrivatelyConstructedWithOpenSubclassKeyMap<V : Java8PrivatelyConstructedWithOpenSubclass> : Map<V, V>
