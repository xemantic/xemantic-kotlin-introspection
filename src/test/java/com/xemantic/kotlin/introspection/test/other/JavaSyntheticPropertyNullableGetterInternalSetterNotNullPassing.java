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

import org.jetbrains.annotations.NotNull;
import com.xemantic.kotlin.introspection.test.KotlinSyntheticPropertyNullableGetterInternalSetter;

/**
 * A generic Java class passing its type variable annotated not null to a Kotlin class passing the nullable one to the getter,
 * and declaring an internal setter of it, which takes no platform type then, so that it sets no property of the nullable type.
 */
public class JavaSyntheticPropertyNullableGetterInternalSetterNotNullPassing<W>
    extends KotlinSyntheticPropertyNullableGetterInternalSetter<@NotNull W> {

}
