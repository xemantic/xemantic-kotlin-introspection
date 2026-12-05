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

package com.xemantic.kotlin.introspection

import com.xemantic.kotlin.test.assert
import kotlin.test.Test

class IdentifiersTest {

    @Test
    fun `should not escape identifiers`() {
        // given
        val names = listOf("name", "_name", "name2", "Ünicode", "data", "value", "open", "by", "get", "it")

        // when
        val escaped = names.map { escapeIdentifier(it) }

        // then
        assert(escaped == names)
    }

    @Test
    fun `should escape hard keywords`() {
        // given
        val names = listOf("in", "is", "object", "fun", "typeof", "null", "true")

        // when
        val escaped = names.map { escapeIdentifier(it) }

        // then
        assert(escaped == listOf("`in`", "`is`", "`object`", "`fun`", "`typeof`", "`null`", "`true`"))
    }

    @Test
    fun `should escape names which are not identifiers`() {
        // given
        val names = listOf("my name", "Dollar\$Nested", "\$Prefixed", " SECOND", "}", "2nd", "a-b")

        // when
        val escaped = names.map { escapeIdentifier(it) }

        // then
        assert(
            escaped == listOf("`my name`", "`Dollar\$Nested`", "`\$Prefixed`", "` SECOND`", "`}`", "`2nd`", "`a-b`")
        )
    }

    @Test
    fun `should escape letter numbers, which are not letters of an identifier`() {
        // when
        val escaped = escapeIdentifier("Ⅻ")

        // then
        assert(escaped == "`Ⅻ`")
    }

    @Test
    fun `should render anonymous context parameter as underscore and escape other context parameter names`() {
        // given - the name of a declared _, of a legacy context receiver, another special name, no name at all
        val names = listOf("<unused var>", "_", "<anonymous>", null, "log", "in")

        // when
        val escaped = names.map { escapeContextParameterName(it) }

        // then
        assert(escaped == listOf("_", "_", "_", "_", "log", "`in`"))
    }

    @Test
    fun `should render context parameters before the declaration`() {
        // given
        val parameters = listOf("log" to "Logger", "<unused var>" to "Raise<E>", "in" to "Ctx")

        // when
        val rendered = formatContextParameters(parameters)

        // then
        assert(rendered == "context(log: Logger, _: Raise<E>, `in`: Ctx) ")
    }

    @Test
    fun `should render no context parameters as empty string`() {
        // when
        val rendered = formatContextParameters(emptyList())

        // then
        assert(rendered == "")
    }

    @Test
    fun `should escape names made of underscores only, which are reserved`() {
        // given
        val names = listOf("_", "__")

        // when
        val escaped = names.map { escapeIdentifier(it) }

        // then
        assert(escaped == listOf("`_`", "`__`"))
    }

    @Test
    fun `should not escape identifier with letters outside of basic multilingual plane`() {
        // given
        val name = "𝑥𝑦" // mathematical italic small x and y

        // when
        val escaped = escapeIdentifier(name)

        // then
        assert(escaped == name)
    }

    @Test
    fun `should unescape each segment of qualified name`() {
        // when
        val unescaped = unescapeQualifiedName("com.example.`in`.Outer.`Dollar\$Nested`.`my name`")

        // then
        assert(unescaped == "com.example.in.Outer.Dollar\$Nested.my name")
    }

    @Test
    fun `should not escape empty name or name containing backtick`() {
        // given
        val names = listOf("", "a`b")

        // when
        val escaped = names.map { escapeIdentifier(it) }

        // then
        assert(escaped == names)
    }

    @Test
    fun `should escape each segment of qualified name`() {
        // when
        val escaped = escapeQualifiedName("com.example.in.Outer.Dollar\$Nested")

        // then
        assert(escaped == "com.example.`in`.Outer.`Dollar\$Nested`")
    }

    @Test
    fun `should name synthetic properties of getters like kotlinc`() {
        // given
        val getterNames = listOf("getName", "getURL", "getUrlX", "getFOObar", "getAB", "get_x", "getÄx", "isActive", "isURL", "is1")

        // when
        val names = getterNames.map { syntheticPropertyName(it) }

        // then - an is getter keeps its name, also of a digit after is, unlike after get,
        // and only ASCII uppercase letters are decapitalized, as verified with kotlinc 2.4.21 and 2.5.0
        assert(names == listOf("name", "url", "urlX", "foObar", "ab", "_x", "Äx", "isActive", "isURL", "is1"))
    }

    @Test
    fun `should not name synthetic properties of methods which are not named like getters`() {
        // given
        val methodNames = listOf("get", "is", "getaB", "isa", "get1", "issue", "getting", "size", "toString")

        // when
        val names = methodNames.map { syntheticPropertyName(it) }

        // then
        assert(names.all { it == null })
    }

    @Test
    fun `should name setters of synthetic properties of getters`() {
        // given
        val getterNames = listOf("getName", "getURL", "isActive")

        // when
        val setterNames = getterNames.map { syntheticPropertySetterName(it) }

        // then
        assert(setterNames == listOf("setName", "setURL", "setActive"))
    }

}
