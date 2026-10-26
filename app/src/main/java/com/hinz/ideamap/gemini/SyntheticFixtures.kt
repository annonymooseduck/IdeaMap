package com.hinz.ideamap.gemini

data class SyntheticFixture(val id: String, val title: String, val text: String)
object SyntheticFixtures {
    val all = listOf(
        SyntheticFixture("garden-v1", "Fictional community garden", "We are planning a fictional community garden. We need raised beds and a rainwater tank. Raised beds make gardening easier to reach. The rainwater tank would reduce tap water use. We could hold a volunteer day to build the beds. We have not decided who will water the plants during holidays."),
        SyntheticFixture("robot-v1", "Fictional robot workshop", "I want to organise a fictional robot workshop. Beginners should build a simple wheeled robot before adding sensors. We could use reusable kits to reduce waste. Reusable kits cost more at first but can serve several classes. [PERSON_1] could demonstrate the sensors at [PLACE_1]. We still need to decide how many kits to buy.")
    )
    fun get(id: String): SyntheticFixture = all.singleOrNull { it.id == id }
        ?: throw IllegalArgumentException("Choose a built-in synthetic example.")
}
