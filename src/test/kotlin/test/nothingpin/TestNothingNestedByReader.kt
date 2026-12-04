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

package com.xemantic.kotlin.introspection.test.nothingpin

// A type parameter of the class whose bound, and the type of the extension, are supertypes of one type of their common class,
// like List<Int>, and List<String>, takes only a type nesting Nothing, like List<Nothing>, which the reader chooses,
// and which does not count, like Nothing itself (#366), unlike a Nothing the class itself gives, see #427, #435

interface NestedProducer<out T>

interface NestedInvariant<T>

interface NestedBox<T>

interface IntListProducer<V : List<Int>> : NestedProducer<V>

// only List<Nothing> is a List<Int>, and a List<String>
fun NestedProducer<List<String>>.stringLists() {}

// only List<Nothing> is a List<Int>, and a List<T> of T : CharSequence
fun <T : CharSequence> NestedProducer<List<T>>.textLists() {}

// a type both a List<Int>, and a Set<T> of T : CharSequence, is a Collection of one type argument, which only Nothing is
fun <T : CharSequence> NestedProducer<Set<T>>.textSets() {}

// List<Int> is a List<Number>
fun NestedProducer<List<Number>>.numberLists() {}

// any type of the reader, like Int
fun <T> NestedProducer<List<T>>.anyLists() {}

// a type of the reader, like interface X : List<Int>, Comparable<String>
fun <T : CharSequence> NestedProducer<Comparable<T>>.textComparables() {}

interface IntListInvariant<V : List<Int>> : NestedInvariant<V>

// only MutableList<Nothing> is a List<Int>, and a MutableList<T> of T : CharSequence
fun <T : CharSequence> NestedInvariant<MutableList<T>>.textMutableLists() {}

interface IntBoxProducer<V : NestedBox<out Int>> : NestedProducer<V>

// only NestedBox<Nothing> is a NestedBox<out Int>, and a NestedBox<out T> of T : CharSequence
fun <T : CharSequence> NestedProducer<NestedBox<out T>>.textBoxes() {}

// the Nothing of MutableList<Nothing> the class gives makes V a List<Nothing>, which counts, see #427
interface PinnedIntListPair<V : List<Int>> : PinPair<MutableList<Nothing>, V>

fun <T : CharSequence> PinPair<MutableList<T>, List<T>>.pinnedTextLists() {}

interface NestedConsumerProducer<in A, out B>

interface IntListConsumerProducer<V : List<Int>> : NestedConsumerProducer<V, V>

// the List<Nothing> the extension gives in the contravariant position is only a type V is a supertype of,
// so that V is still a List<Nothing> the reader chooses
fun NestedConsumerProducer<List<Nothing>, List<String>>.nothingConsumedStringLists() {}
