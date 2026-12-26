package app.event_scope.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DefinitionRulesTest {
    private fun codes(l: List<ValidationError>) = l.map { it.code }

    @Test fun modeLockedOnceRecordsExist() {
        assertTrue(DefinitionRules.canChangeMode(0))
        assertFalse(DefinitionRules.canChangeMode(1))
        val e = DefinitionRules.validateChange(def(EventMode.POINT), def(EventMode.DURATION), 3, emptyList(), emptyList(), emptyMap())
        assertEquals(listOf("mode_locked"), codes(e))
    }

    @Test fun fieldTypeLockedOnceValuesExist() {
        val old = listOf(field("f", FieldType.TEXT))
        val new = listOf(field("f", FieldType.NUMBER))
        assertEquals(listOf("type_locked"), codes(DefinitionRules.validateChange(def(), def(), 1, old, new, mapOf("f" to 2))))
        assertTrue(DefinitionRules.validateChange(def(), def(), 1, old, new, mapOf("f" to 0)).isEmpty())
    }

    @Test fun editingAFieldKeepsTheSettingsTheEditorDoesNotShow() {
        val config = FieldConfig(decimals = 1, unit = "km", min = 0.0, max = 100.0)
        val old = field("n", FieldType.NUMBER, config = config)
        assertEquals(config.copy(unit = "mi"), DefinitionRules.editedConfig(old, FieldType.NUMBER, 5, "mi"))
        val text = field("t", FieldType.TEXT, config = FieldConfig(maxLength = 20))
        assertEquals(FieldConfig(maxLength = 20), DefinitionRules.editedConfig(text, FieldType.TEXT, 5, ""))
    }

    @Test fun changingAFieldTypeOrAddingAFieldStartsFromAnEmptyConfig() {
        val old = field("n", FieldType.NUMBER, config = FieldConfig(decimals = 1, unit = "km", min = 0.0))
        assertEquals(FieldConfig(scale = 10), DefinitionRules.editedConfig(old, FieldType.RATING, 10, "km"))
        assertEquals(FieldConfig(unit = "km"), DefinitionRules.editedConfig(null, FieldType.NUMBER, 5, "km"))
    }

    @Test fun addingFieldAlwaysAllowedAndOldRecordsStayValid() {
        val old = listOf(field("a", FieldType.TEXT))
        val new = old + field("b", FieldType.NUMBER)
        assertTrue(DefinitionRules.validateChange(def(), def(), 5, old, new, emptyMap()).isEmpty())
    }

    @Test fun removingFieldMustArchive() {
        val old = listOf(field("a", FieldType.TEXT))
        assertEquals(listOf("field_removed_use_archive"), codes(DefinitionRules.validateChange(def(), def(), 5, old, emptyList(), emptyMap())))
        val archived = listOf(field("a", FieldType.TEXT, archived = true))
        assertTrue(DefinitionRules.validateChange(def(), def(), 5, old, archived, emptyMap()).isEmpty())
    }

    @Test fun quickLogNeedsDefaultsOnRequiredFields() {
        assertFalse(DefinitionRules.canBeQuickLog(listOf(field("a", FieldType.NUMBER, required = true))))
        assertTrue(DefinitionRules.canBeQuickLog(listOf(field("a", FieldType.NUMBER, required = true, default = "1"))))
        assertTrue(DefinitionRules.canBeQuickLog(listOf(field("a", FieldType.NUMBER, required = true, archived = true))))
    }

    @Test fun makingFieldRequiredDoesNotInvalidateExistingChange() {
        val old = listOf(field("a", FieldType.TEXT))
        val new = listOf(field("a", FieldType.TEXT, required = true))
        assertTrue(DefinitionRules.validateChange(def(), def(), 5, old, new, emptyMap()).isEmpty())
    }

    @Test fun recordEndBeforeStartRejectedZeroLengthAllowed() {
        assertEquals(listOf("end_before_start"), codes(DefinitionRules.validateRecord(def(), emptyList(), rec(2000, 1000))))
        assertTrue(DefinitionRules.validateRecord(def(), emptyList(), rec(2000, 2000)).isEmpty())
        assertTrue(DefinitionRules.validateRecord(def(), emptyList(), rec(2000, null)).isEmpty())
    }

    @Test fun pointRecordCannotHaveEnd() {
        assertEquals(listOf("point_has_end"), codes(DefinitionRules.validateRecord(def(EventMode.POINT), emptyList(), rec(1, 2))))
    }

    @Test fun requiredMissingAndArchivedIgnored() {
        val fields = listOf(field("a", FieldType.TEXT, required = true), field("b", FieldType.TEXT, required = true, archived = true))
        assertEquals(listOf("required"), codes(DefinitionRules.validateRecord(def(), fields, rec())))
    }

    @Test fun numberRangeAndRatingScale() {
        val n = field("n", FieldType.NUMBER, config = FieldConfig(min = 0.0, max = 10.0))
        val r = field("r", FieldType.RATING, config = FieldConfig(scale = 5))
        val ok = rec(1, 2, FieldValue("n", num = 5.0), FieldValue("r", num = 3.0))
        assertTrue(DefinitionRules.validateRecord(def(), listOf(n, r), ok).isEmpty())
        val bad = rec(1, 2, FieldValue("n", num = 11.0), FieldValue("r", num = 6.0))
        assertEquals(listOf("out_of_range", "out_of_range"), codes(DefinitionRules.validateRecord(def(), listOf(n, r), bad)))
    }

    @Test fun archivedOptionRejectedForNewButKeptForExisting() {
        val f = field("s", FieldType.SINGLE_SELECT)
        val r = rec(1, 2, FieldValue("s", optionId = "old"))
        val active = mapOf("s" to setOf("new"))
        assertEquals(listOf("option_unavailable"), codes(DefinitionRules.validateRecord(def(), listOf(f), r, active)))
        assertTrue(DefinitionRules.validateRecord(def(), listOf(f), r, active, previous = r).isEmpty())
    }

    @Test fun multiSelectAllowsSeveralValuesOthersDont() {
        val m = field("m", FieldType.MULTI_SELECT)
        val t = field("t", FieldType.TEXT)
        val r = rec(1, 2, FieldValue("m", optionId = "a"), FieldValue("m", optionId = "b"), FieldValue("t", text = "x"), FieldValue("t", text = "y"))
        assertEquals(listOf("too_many_values"), codes(DefinitionRules.validateRecord(def(), listOf(m, t), r)))
    }

    @Test fun fieldValueNeedsExactlyOneColumn() {
        assertFailsWith<IllegalArgumentException> { FieldValue("f") }
        assertFailsWith<IllegalArgumentException> { FieldValue("f", num = 1.0, text = "x") }
    }
}
