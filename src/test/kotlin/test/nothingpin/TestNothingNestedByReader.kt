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

// a type which is a MutableList<Any> takes Any as the type argument of each of its supertypes, like Collection<Any>,
// so that only Nothing is also a Set<String>, see #464
interface AnyMutableListProducer<V : MutableList<Any>> : NestedProducer<V>

// a type which is a MutableList<Int?> is a List<Int?>
interface NullableIntMutableListProducer<V : MutableList<Int?>> : NestedProducer<V>

// only Nothing is a MutableList<Any>, and a Set<String>, as their common Collection takes Any, which is no String
fun NestedProducer<Set<String>>.anyListsAsStringSets() {}

// only Nothing is a MutableList<Any>, and a List<T> of T : CharSequence
fun <T : CharSequence> NestedProducer<List<T>>.anyListsAsTextLists() {}

// only Nothing is a MutableList<Any>, and a MutableList<out String>
fun NestedProducer<MutableList<out String>>.anyListsAsStringMutableLists() {}

// only Nothing is a MutableList<Any>, and a MutableList<in Any?>, as Any? is no Any
fun NestedProducer<MutableList<in Any?>>.anyListsAsNullableConsumers() {}

// a MutableList<Any> is a MutableList<in Int>
fun NestedProducer<MutableList<in Int>>.anyListsAsIntConsumers() {}

// a MutableList<Any> is a Collection<Any>
fun NestedProducer<Collection<Any>>.anyListsAsAnyCollections() {}

// a type of the reader, like interface X : MutableList<Any>, Set<Any>
fun <T> NestedProducer<Set<T>>.anyListsAsSets() {}

// a MutableList<Any> is a List<T> of T : Any, while a MutableList<Int?> is not, as Int? is no Any
fun <T : Any> NestedProducer<List<T>>.notNullLists() {}

// only Nothing is a MutableList<Any>, and a java.util.ArrayList<String>, which is a MutableList<String>
fun NestedProducer<java.util.ArrayList<String>>.anyListsAsStringArrayLists() {}

// a java.util.ArrayList<Any> is a MutableList<Any>
fun NestedProducer<java.util.ArrayList<Any>>.anyListsAsAnyArrayLists() {}

// only Nothing is a MutableList<Any>, and a MutableList<T> of T : Comparable<T>, as Any is no Comparable
fun <T : Comparable<T>> NestedProducer<MutableList<T>>.anyListsAsComparableMutableLists() {}

// V? passed on, a subtype of the nullable types of the extension only when V is a subtype of them
interface AnyMutableListNullableProducer<V : MutableList<Any>> : NestedProducer<V?>

// only Nothing is a MutableList<Any>, and a Set<String>
fun NestedProducer<Set<String>?>.anyListsAsNullableStringSets() {}

// a MutableList<Any> is a Collection<Any>
fun NestedProducer<Collection<Any>?>.anyListsAsNullableAnyCollections() {}

// a java.util.ArrayList<Any> passes Any on to MutableList of either nullability, as kotlinc takes it for Any!
interface AnyArrayListProducer<V : java.util.ArrayList<Any>> : NestedProducer<V>

// only Nothing is a java.util.ArrayList<Any>, and a Set<String>
fun NestedProducer<Set<String>>.anyArrayListsAsStringSets() {}

// a type of the reader, like abstract class X : java.util.ArrayList<Any>(), MutableList<Any?>
fun NestedProducer<MutableList<Any?>>.anyArrayListsAsNullableMutableLists() {}

// a Kotlin class passing its type parameter on through a Java class, of either nullability then, like E! of MutableList<E!>
abstract class JavaBackedList<E> : java.util.AbstractList<E>()

interface AnyJavaBackedListProducer<V : JavaBackedList<Any>> : NestedProducer<V>

// a nullable type argument a generic Java class passes on stays nullable, Any? of MutableList<Any?> for java.util.ArrayList<Any?>
interface NullableAnyArrayListProducer<V : java.util.ArrayList<Any?>> : NestedProducer<V>

// only Nothing is a java.util.ArrayList<Any?>, and a List<Any>, as Any? is no Any
fun NestedProducer<List<Any>>.nullableArrayListsAsAnyLists() {}

// only Nothing is a MutableList<Any>, and a java.util.ArrayList<Any?>
fun NestedProducer<java.util.ArrayList<Any?>>.anyListsAsNullableArrayLists() {}
