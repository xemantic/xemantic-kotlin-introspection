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

// A type parameter of the extension which an invariant position pins to Nothing makes a type parameter of the class
// a subtype of it only Nothing, which does not count (#366), while a contravariant position takes any type then, see #427

interface PinPair<A, out B>

interface PinConsumerPair<A, in B>

interface PinNothingPair<V> : PinPair<MutableList<Nothing>, V>

// V is a subtype of T, which is Nothing
fun <T> PinPair<MutableList<T>, T>.pinnedSame() {}

// V is a subtype of U, a subtype of T, which is Nothing
fun <T, U : T> PinPair<MutableList<out T>, U>.pinnedThroughBound() {}

// U is Nothing, and T a supertype of V
fun <T, U : T> PinPair<MutableList<out U>, T>.pinnedLowerBound() {}

// MutableList<V> is compared with MutableList<out Nothing>, both of which T is inferred from
interface PinOutNothingListPair<V> : PinPair<MutableList<out Nothing>, MutableList<V>>

fun <T> PinPair<T, T>.pinnedCompared() {}

interface PinNullableNothingListConsumerPair<V> : PinConsumerPair<MutableList<Nothing?>, MutableList<V>>

fun <T> PinConsumerPair<T, T>.pinnedConsumedCompared() {}

// T of Nothing is a subtype of any V
interface PinNothingConsumerPair<V> : PinConsumerPair<MutableList<Nothing>, V>

fun <T> PinConsumerPair<MutableList<out T>, T>.pinnedConsumed() {}

// a type parameter bounded by one which is never nullable is never nullable either, see #427

interface PinProducerPair<out A, out B>

interface PinNullableProducerPair<V> : PinProducerPair<V?, V?>

fun <W : Any, U : W> PinProducerPair<U, U>.chainedNotNullable() {}

fun <T, W : T & Any, U : W> PinProducerPair<T, U>.chainedDefinitelyNotNullable() {}

fun <W, U : W> PinProducerPair<U, U>.chainedNullable() {}
