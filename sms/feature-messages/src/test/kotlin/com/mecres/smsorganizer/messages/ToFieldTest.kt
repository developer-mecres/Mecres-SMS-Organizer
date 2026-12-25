package com.mecres.smsorganizer.messages

import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.ContactNumber
import org.junit.Test

class ToFieldTest {
    @Test fun splitsChosenPeopleFromWhatIsBeingTyped() {
        assertThat(ToField.chosen("111, 222; As")).containsExactly("111", "222").inOrder()
        assertThat(ToField.draft("111, 222; As")).isEqualTo("As")
        assertThat(ToField.chosen("111")).isEmpty()
        assertThat(ToField.draft("")).isEmpty()
        assertThat(ToField.withDraft("111,x", "y")).isEqualTo("111,y")
    }

    @Test fun aSuggestionIsAppendedAndReplacesOnlyTheSearchText() {
        assertThat(ToField.add("+15550100,as", "+15550111")).isEqualTo("+15550100,+15550111,")
        assertThat(ToField.add("+91 98765 43210,", "098765 43210")).isEqualTo("+91 98765 43210,")
        assertThat(ToField.add("", "12345,,9")).isEqualTo("12345,")
    }

    @Test fun removingOneKeepsTheRest() {
        assertThat(ToField.remove("111,222,33", 0)).isEqualTo("222,33")
    }

    @Test fun pickerAddsRemovesAndKeepsTypedNumbers() {
        val listed = listOf("111111111", "222222222")
        assertThat(ToField.select("111111111,999,", listed, listOf("222222222"))).isEqualTo("999,222222222,")
        assertThat(ToField.select("555", listed, listOf("111111111"))).isEqualTo("555,111111111,")
        assertThat(ToField.select("ash", listed, emptyList())).isEmpty()
    }

    @Test fun searchMatchesNameOrNumber() {
        val all = listOf(ContactNumber("Asha", "098765 43210"), ContactNumber("Ben", "121"))
        assertThat(filterContacts(all, "ash")).containsExactly(all[0])
        assertThat(filterContacts(all, "8765 43")).containsExactly(all[0])
        assertThat(filterContacts(all, " ")).isEqualTo(all)
        assertThat(filterContacts(all, "zed")).isEmpty()
    }
}
