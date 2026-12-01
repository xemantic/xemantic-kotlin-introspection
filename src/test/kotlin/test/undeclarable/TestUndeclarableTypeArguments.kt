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

package com.xemantic.kotlin.introspection.test.undeclarable

// A type argument which no type of another module can be declared as, other than Nothing, which does not count (#366),
// makes no extension callable, like a subtype of a sealed class of another module, and of CharSequence,
// unless a subclass of the classpath is one, see #427

interface UndeclarableProducer<out T>

sealed class UndeclarableSealed

class UndeclarableSealedLeaf : UndeclarableSealed()

sealed class UndeclarableSealedText

abstract class UndeclarableSealedTextLeaf : UndeclarableSealedText(), CharSequence

abstract class UndeclarablePrivatelyConstructed private constructor()

interface UndeclarableTexts<V : CharSequence> : UndeclarableProducer<V>

interface UndeclarableAnything<V> : UndeclarableProducer<V>

fun UndeclarableProducer<UndeclarableSealed>.producedSealed() {}

fun <T : UndeclarableSealed> UndeclarableProducer<T>.producedSealedSubtype() {}

fun UndeclarableProducer<UndeclarableSealedText>.producedSealedText() {}

fun UndeclarableProducer<UndeclarablePrivatelyConstructed>.producedPrivatelyConstructed() {}

// a type parameter only a type argument given explicitly tells, like W of x.givenNothing<_, W>(), is told by a type
// which can be declared, not by Nothing, see #427

interface UndeclarableStrings : UndeclarableProducer<String>

fun <T, W : Nothing> UndeclarableProducer<T>.givenNothing() {}

fun <T, W : Nothing?> UndeclarableProducer<T>.givenNullableNothing() {}

fun <T, W> UndeclarableProducer<T>.givenSealedText() where W : UndeclarableSealed, W : CharSequence {}

fun <T, W> UndeclarableProducer<T>.givenSealedTextLeaf() where W : UndeclarableSealedText, W : CharSequence {}

fun <T, W : UndeclarableSealed> UndeclarableProducer<T>.givenSealed() {}
