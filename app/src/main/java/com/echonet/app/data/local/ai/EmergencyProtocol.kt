package com.echonet.app.data.local.ai

/**
 * Categories of emergency situations that ECHO-NET can provide guidance for.
 */
enum class EmergencyCategory {
    MEDICAL,
    SURVIVAL,
    RESCUE,
    NAVIGATION,
    MENTAL_HEALTH
}

/**
 * Represents a single offline emergency protocol with both concise (disaster-mode)
 * and detailed (normal-mode) instructions.
 *
 * @property id Unique identifier for this protocol.
 * @property category The [EmergencyCategory] this protocol belongs to.
 * @property title Human-readable title of the protocol.
 * @property triggerKeywords Keywords that, when found in a user query, activate this protocol.
 * @property shortInstructions Concise, stress-readable steps for disaster mode.
 * @property detailedInstructions Thorough step-by-step instructions for normal mode.
 * @property offlinePriorityLevel Priority ranking where 1 = critical/life-threatening and 5 = informational.
 */
data class EmergencyProtocol(
    val id: String,
    val category: EmergencyCategory,
    val title: String,
    val triggerKeywords: List<String>,
    val shortInstructions: String,
    val detailedInstructions: String,
    val offlinePriorityLevel: Int
)

/**
 * Offline knowledge base containing all built-in emergency protocols.
 *
 * These protocols are designed to work with **zero network connectivity** and
 * **zero AI runtime dependencies**. Every protocol provides numbered, actionable
 * steps that a panicking person can follow under extreme stress.
 */
object EmergencyProtocols {

    /** Complete list of all 12 built-in emergency protocols. */
    val ALL: List<EmergencyProtocol> = listOf(

        // ── MEDICAL ────────────────────────────────────────────────

        EmergencyProtocol(
            id = "med_cpr",
            category = EmergencyCategory.MEDICAL,
            title = "CPR (Cardiopulmonary Resuscitation)",
            triggerKeywords = listOf(
                "cpr", "heart stop", "not breathing", "cardiac",
                "no pulse", "chest compression"
            ),
            shortInstructions = """
                |1. **Check response** — tap shoulders, shout "Are you okay?"
                |2. **Call for help** — ask someone nearby to call emergency services
                |3. **Open airway** — tilt head back, lift chin
                |4. **30 chest compressions** — center of chest, **hard & fast**, **100-120 per minute**, 2 inches deep
                |5. **2 rescue breaths** — pinch nose, seal mouth, blow 1 second each
                |6. **Repeat** 30:2 cycle until help arrives or person responds
                |⚠️ **Do NOT stop** compressions unless the person starts breathing
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Check responsiveness** — tap both shoulders firmly, shout "Are you okay?" near both ears. Look for any movement, coughing, or breathing.
                |2. **Call for help** — if someone is nearby, direct them to call emergency services. If alone, call first, then begin CPR. Put the phone on speaker.
                |3. **Place the person** on a **firm, flat surface** face-up.
                |4. **Open the airway** — place one hand on the forehead and gently tilt the head back. Lift the chin with two fingers of the other hand.
                |5. **Check for breathing** — look at the chest for movement, listen for breath sounds, and feel for air on your cheek for **no more than 10 seconds**. Gasping is NOT normal breathing.
                |6. **Begin chest compressions:**
                |   - Place the heel of one hand on the **center of the chest** (lower half of the breastbone).
                |   - Place the other hand on top, interlace fingers.
                |   - Keep arms straight, shoulders directly above hands.
                |   - Push **hard and fast**: at least **2 inches (5 cm) deep**, rate of **100–120 compressions per minute**.
                |   - Allow full chest recoil between compressions.
                |   - Perform **30 compressions**.
                |7. **Give 2 rescue breaths:**
                |   - Pinch the nose shut.
                |   - Create a complete seal over the mouth.
                |   - Blow for about **1 second** each, watching for the chest to rise.
                |   - If the chest does not rise, re-tilt the head and try again.
                |8. **Repeat the 30:2 cycle** without interruption until:
                |   - Emergency medical help arrives and takes over
                |   - An AED becomes available
                |   - The person starts breathing normally
                |   - You are physically unable to continue
                |9. **Child CPR differences (ages 1–8):**
                |   - Use **one hand** for compressions (or two for larger children).
                |   - Compress about **one-third the depth** of the chest (~2 inches / 5 cm).
                |   - Same 30:2 ratio for single rescuer.
                |10. **Infant CPR (under 1 year):**
                |    - Use **two fingers** on the breastbone, just below the nipple line.
                |    - Compress about **1.5 inches (4 cm)**.
                |    - Cover both mouth AND nose with your mouth for breaths.
                |
                |⚠️ **Do NOT stop compressions** to check for a pulse repeatedly — minimise interruptions.
                |⚠️ It is better to perform **compression-only CPR** than no CPR at all if you are uncomfortable giving breaths.
            """.trimMargin().trim(),
            offlinePriorityLevel = 1
        ),

        EmergencyProtocol(
            id = "med_bleeding",
            category = EmergencyCategory.MEDICAL,
            title = "Severe Bleeding Control",
            triggerKeywords = listOf(
                "bleed", "blood", "hemorrh", "laceration", "wound", "cut"
            ),
            shortInstructions = """
                |1. **Apply direct pressure** — press firmly with a clean cloth or clothing
                |2. **Do NOT remove the cloth** — add more layers on top if blood soaks through
                |3. **Elevate** the injured limb above the heart if possible
                |4. **Tourniquet** — if bleeding won't stop on a limb, tie **2-3 inches above wound**, pull tight
                |5. **Note the time** you applied the tourniquet
                |⚠️ **Do NOT** remove objects embedded in the wound
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Ensure your safety first** — wear gloves or use a barrier (plastic bag) if available to avoid blood-borne pathogens.
                |2. **Expose the wound** — cut or remove clothing to clearly see the injury.
                |3. **Apply direct, firm pressure:**
                |   - Use a clean cloth, gauze, or any available fabric.
                |   - Press firmly with the palm of your hand directly on the wound.
                |   - Maintain **constant, uninterrupted pressure** for at least **10–15 minutes**.
                |4. **Do NOT remove the initial cloth** — if blood soaks through, place additional layers on top and continue pressing.
                |5. **Elevate** the injured area above the level of the heart if the injury allows and there is no suspected fracture.
                |6. **When to apply a tourniquet:**
                |   - Use ONLY on **limbs** (arms or legs) when direct pressure fails to control life-threatening bleeding.
                |   - Place the tourniquet **2–3 inches (5–8 cm) above** the wound, NOT on a joint.
                |   - Tighten until the bleeding stops.
                |   - **Write the time of application** on the tourniquet or on the person's skin near it.
                |   - ⚠️ **Do NOT loosen** the tourniquet once applied — wait for medical professionals.
                |7. **What NOT to do:**
                |   - ⚠️ Do NOT remove embedded objects (knives, glass, debris) — stabilize them in place with padding.
                |   - ⚠️ Do NOT apply a tourniquet to the neck, chest, or abdomen.
                |   - ⚠️ Do NOT use a tourniquet that is too narrow (e.g., wire, string) — it can cause tissue damage.
                |   - ⚠️ Do NOT repeatedly lift the dressing to check the wound — this disrupts clot formation.
                |8. **Monitor the person** for signs of shock: pale/cool skin, rapid breathing, confusion, weakness.
                |9. **Keep the person still and warm** while waiting for help.
            """.trimMargin().trim(),
            offlinePriorityLevel = 1
        ),

        EmergencyProtocol(
            id = "med_burns",
            category = EmergencyCategory.MEDICAL,
            title = "Burn Treatment",
            triggerKeywords = listOf("burn", "scald", "thermal"),
            shortInstructions = """
                |1. **Remove** from the heat source immediately
                |2. **Cool with running water** for **10–20 minutes** — start NOW
                |3. **Remove** jewelry/clothing near the burn (before swelling)
                |4. **Cover** loosely with a **sterile, non-stick** dressing or cling wrap
                |5. ⚠️ **Do NOT** apply ice, butter, toothpaste, or any cream
                |6. ⚠️ **Do NOT** burst blisters
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Remove the person from the heat source** immediately. Ensure the area is safe.
                |2. **Cool the burn under cool (not cold) running water** for **10–20 minutes**. This is the single most effective first-aid treatment. Start as soon as possible.
                |3. **Remove clothing and jewelry** near the burned area before swelling begins. Do NOT remove anything stuck to the skin.
                |4. **Assess the burn severity:**
                |   - **1st degree** — red, painful, no blisters (e.g., mild sunburn). Treat at home.
                |   - **2nd degree** — red, blistered, very painful, swelling. Seek medical help if larger than 3 inches.
                |   - **3rd degree** — white/charred, leathery, may be painless due to nerve damage. **Seek immediate medical help**.
                |5. **Cover the burn** loosely with a sterile non-stick dressing, clean cling wrap, or a clean, smooth cloth. Do NOT wrap tightly.
                |6. **Chemical burns:**
                |   - Remove contaminated clothing carefully.
                |   - Flush with **large amounts of running water for 20+ minutes**.
                |   - Do NOT try to neutralize the chemical.
                |   - Note the chemical name if possible for medical responders.
                |7. **Electrical burns:**
                |   - ⚠️ **Do NOT touch** the person if they are still in contact with the electrical source.
                |   - Disconnect the power source or use a non-conductive object to separate them.
                |   - Electrical burns may be deeper than they appear — **always seek medical attention**.
                |   - Monitor for heart rhythm problems (cardiac arrest risk).
                |8. **When to seek immediate medical help:**
                |   - Burns on the face, hands, feet, genitals, or major joints
                |   - Burns that go all the way around a limb
                |   - Burns larger than the person's palm
                |   - All 3rd-degree burns
                |   - All chemical or electrical burns
                |   - Burns in children or elderly
                |
                |⚠️ **Do NOT** apply ice, butter, oil, toothpaste, or any home remedies.
                |⚠️ **Do NOT** burst blisters — they protect against infection.
                |⚠️ **Do NOT** use fluffy cotton or adhesive dressings directly on the burn.
            """.trimMargin().trim(),
            offlinePriorityLevel = 2
        ),

        EmergencyProtocol(
            id = "med_choking",
            category = EmergencyCategory.MEDICAL,
            title = "Choking Response",
            triggerKeywords = listOf(
                "choking", "choke", "can't breathe", "airway blocked", "heimlich"
            ),
            shortInstructions = """
                |1. **Ask** "Are you choking?" — if they cannot speak, cough, or breathe, act NOW
                |2. **5 back blows** — lean them forward, strike firmly between shoulder blades with heel of hand
                |3. **5 abdominal thrusts** (Heimlich) — stand behind, fist above navel, pull sharply inward and upward
                |4. **Repeat** 5 back blows → 5 thrusts until object is expelled
                |5. If person becomes **unconscious**, lower to ground and begin **CPR**
                |⚠️ **Do NOT** do blind finger sweeps
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Identify choking** — the person may clutch their throat, be unable to speak/cough/breathe, turn blue, or make high-pitched sounds.
                |2. **If the person CAN cough forcefully**, encourage them to keep coughing. Do NOT interfere.
                |3. **If the person CANNOT cough, speak, or breathe:**
                |   - **5 back blows:** Stand to the side and slightly behind. Support their chest with one hand and lean them forward. Deliver **5 firm blows** between the shoulder blades using the heel of your other hand.
                |   - **5 abdominal thrusts (Heimlich maneuver):** Stand directly behind the person. Place your fist **above the navel and below the ribcage**. Grasp your fist with the other hand. Pull sharply **inward and upward** in a J-shaped motion.
                |4. **Repeat** the cycle of 5 back blows and 5 abdominal thrusts until:
                |   - The object is expelled
                |   - The person can breathe/cough/speak
                |   - The person becomes unconscious
                |5. **Infant choking (under 1 year):**
                |   - Hold the infant **face-down** along your forearm, supporting the head.
                |   - Deliver **5 back blows** between the shoulder blades with the heel of your hand.
                |   - Turn the infant **face-up**. Give **5 chest thrusts** using two fingers on the breastbone, just below the nipple line.
                |   - ⚠️ **Do NOT** perform abdominal thrusts on infants.
                |6. **If the person becomes unconscious:**
                |   - Lower them gently to the ground.
                |   - Begin **CPR** immediately (30 compressions, 2 breaths).
                |   - **Before giving breaths**, look into the mouth — if you can SEE the object, remove it. Do NOT do blind finger sweeps.
                |7. **When to stop:**
                |   - The object is successfully expelled.
                |   - Medical professionals arrive and take over.
                |   - You begin CPR for an unconscious choking victim.
                |
                |⚠️ **Do NOT** do blind finger sweeps — this can push the object deeper.
                |⚠️ **Do NOT** use abdominal thrusts on pregnant women or obese individuals — use **chest thrusts** instead.
                |⚠️ Even if the object is expelled, seek medical evaluation for possible internal injury.
            """.trimMargin().trim(),
            offlinePriorityLevel = 1
        ),

        EmergencyProtocol(
            id = "med_fracture",
            category = EmergencyCategory.MEDICAL,
            title = "Fracture Stabilization",
            triggerKeywords = listOf(
                "fracture", "broken bone", "break", "splint", "dislocation"
            ),
            shortInstructions = """
                |1. **Do NOT move** the injured limb or try to realign the bone
                |2. **Immobilize** — splint with any rigid material (stick, board, rolled magazine)
                |3. **Pad** the splint with cloth for comfort
                |4. **Secure** the splint above AND below the fracture site
                |5. **Check circulation** — fingers/toes should be warm and pink after splinting
                |⚠️ **Do NOT** push exposed bone back in
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Do NOT move the injured area** unless the person is in immediate danger. Movement can worsen the fracture and damage nerves/blood vessels.
                |2. **Do NOT attempt to realign** or straighten the bone.
                |3. **Control any bleeding** by applying gentle pressure around (not directly on) the fracture site with a clean cloth.
                |4. **Immobilize the injury with a splint:**
                |   - Use any rigid material: sticks, boards, rolled newspapers/magazines, or even a pillow.
                |   - The splint should extend **beyond the joints above and below** the fracture.
                |   - **Pad the splint** with soft cloth, clothing, or towels to prevent pressure sores.
                |   - Secure the splint with strips of cloth, belts, tape, or bandages. Tie firmly but not so tight as to cut off circulation.
                |5. **Open (compound) fracture handling:**
                |   - ⚠️ **Do NOT push exposed bone** back under the skin.
                |   - Cover the wound with a **clean, moist dressing** to prevent drying.
                |   - Stabilize the limb in the position found.
                |   - This is a **medical emergency** — infection risk is high.
                |6. **Check circulation after splinting:**
                |   - Check fingers or toes beyond the splint for **warmth, color, and sensation**.
                |   - Ask the person if they feel tingling, numbness, or increased pain.
                |   - If circulation seems compromised (blue, cold, no pulse), loosen the bindings slightly.
                |7. **Apply a cold pack** (wrapped in cloth) near the injury to reduce swelling — **20 minutes on, 20 minutes off**.
                |8. **Elevate** the injured limb above heart level if possible and if it does not cause more pain.
                |9. **Monitor for shock:** pale skin, rapid breathing, confusion. Keep the person warm and calm.
                |
                |⚠️ **Do NOT** give food or drink if surgery may be needed.
                |⚠️ **Do NOT** attempt to "set" the bone yourself.
                |⚠️ Suspected **spinal fracture** — do NOT move the person. Stabilize head and neck and wait for help.
            """.trimMargin().trim(),
            offlinePriorityLevel = 2
        ),

        EmergencyProtocol(
            id = "med_unconscious_shock",
            category = EmergencyCategory.MEDICAL,
            title = "Unconsciousness & Shock Management",
            triggerKeywords = listOf(
                "unconscious", "faint", "passed out", "unresponsive",
                "shock", "pale", "cold sweat"
            ),
            shortInstructions = """
                |1. **Check breathing** — look, listen, feel for 10 seconds
                |2. If breathing: place in **recovery position** (on their side)
                |3. If NOT breathing: begin **CPR** immediately
                |4. **Elevate legs** 12 inches (if no spinal/leg injury)
                |5. **Keep warm** — cover with blanket or clothing
                |6. ⚠️ **Do NOT** give food or water to an unconscious person
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Check responsiveness** — tap shoulders, shout near both ears. Look for any reaction.
                |2. **Check breathing** — tilt head back, lift chin. Look for chest rise, listen for breath sounds, feel for air on your cheek. Do this for **no more than 10 seconds**.
                |3. **If the person IS breathing:**
                |   - Place in the **recovery position** (on their side):
                |     a. Kneel beside the person.
                |     b. Place the arm nearest to you at a right angle.
                |     c. Bring the far arm across the chest, hand against the near cheek.
                |     d. Pull the far knee up, then roll the person toward you onto their side.
                |     e. Adjust the top leg so hip and knee are at right angles.
                |     f. Tilt the head back to keep the airway open.
                |4. **If the person is NOT breathing** — begin CPR immediately (30 compressions, 2 breaths).
                |5. **Managing shock:**
                |   - Lay the person flat on their back.
                |   - **Elevate the legs** about 12 inches (30 cm) — this helps return blood to vital organs. Do NOT elevate if there is a head, neck, spine, or leg injury.
                |   - **Keep the person warm** — cover with blankets, coats, or any available insulation.
                |   - Loosen tight clothing (belts, collars, etc.).
                |6. **Types of shock to be aware of:**
                |   - **Hypovolemic** (blood/fluid loss) — most common, look for bleeding.
                |   - **Anaphylactic** (severe allergic reaction) — look for swelling, hives, difficulty breathing.
                |   - **Cardiogenic** (heart failure) — chest pain, irregular pulse.
                |7. **Spinal injury precautions:**
                |   - If you suspect a spinal injury (fall, vehicle accident, diving accident), do NOT move the person.
                |   - Stabilize the head and neck in the position found.
                |   - Only move if there is an immediate life threat (fire, flooding).
                |8. **Monitor continuously:**
                |   - Check breathing every 1–2 minutes.
                |   - Note any changes in consciousness, skin color, or breathing rate.
                |   - Be prepared to begin CPR if breathing stops.
                |
                |⚠️ **Do NOT** give food or water to an unconscious person — choking risk.
                |⚠️ **Do NOT** slap or throw water on the face to "wake them up."
                |⚠️ **Do NOT** leave an unconscious person lying on their back (unless performing CPR) — they can choke on vomit.
            """.trimMargin().trim(),
            offlinePriorityLevel = 1
        ),

        // ── SURVIVAL ───────────────────────────────────────────────

        EmergencyProtocol(
            id = "surv_dehydration",
            category = EmergencyCategory.SURVIVAL,
            title = "Dehydration Management",
            triggerKeywords = listOf(
                "dehydrat", "thirst", "no water", "dry mouth", "heat exhaust"
            ),
            shortInstructions = """
                |1. **Move to shade** or the coolest available area
                |2. **Sip water slowly** — small, frequent sips (do NOT gulp)
                |3. **ORS** if available — mix and drink steadily
                |4. **Cool the body** — wet cloth on neck, wrists, forehead
                |5. **Rest** — stop all physical activity
                |⚠️ If person is **confused or not urinating**, this is **severe** — seek help
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Move the person to shade** or the coolest environment available. Remove excess clothing.
                |2. **Rehydrate slowly:**
                |   - Give **small, frequent sips** of water. Do NOT allow gulping — it can cause vomiting.
                |   - If available, use an **Oral Rehydration Solution (ORS)**.
                |   - **Improvised ORS recipe:** Mix **6 level teaspoons of sugar** and **½ level teaspoon of salt** in **1 liter of clean water**. Stir until dissolved.
                |3. **Cool the body:**
                |   - Apply wet cloths to the neck, armpits, wrists, and forehead.
                |   - Fan the person to increase evaporative cooling.
                |   - If possible, lightly spray or sponge the skin with cool water.
                |4. **Rest** — stop all physical exertion. Lie down if possible.
                |5. **Signs of mild dehydration:** thirst, dry mouth, dark yellow urine, headache, dizziness.
                |6. **Signs of SEVERE dehydration (seek help immediately):**
                |   - No urination for 8+ hours
                |   - Very dark or no urine
                |   - Rapid heartbeat, rapid breathing
                |   - Confusion, irritability, or unconsciousness
                |   - Sunken eyes, dry skin that doesn't bounce back when pinched
                |   - Fainting
                |7. **Prevention tips:**
                |   - Drink water **before** feeling thirsty, especially in hot conditions.
                |   - Avoid alcohol and caffeine — they increase fluid loss.
                |   - Limit activity during the hottest part of the day (10 AM – 4 PM).
                |
                |⚠️ **Do NOT** give sugary drinks, alcohol, or caffeine as primary rehydration.
                |⚠️ If the person is **unconscious**, do NOT give fluids by mouth — place in recovery position and seek help.
            """.trimMargin().trim(),
            offlinePriorityLevel = 2
        ),

        EmergencyProtocol(
            id = "surv_hypothermia",
            category = EmergencyCategory.SURVIVAL,
            title = "Hypothermia & Cold Exposure",
            triggerKeywords = listOf(
                "hypothermia", "freezing", "cold exposure", "frostbite", "shivering"
            ),
            shortInstructions = """
                |1. **Move to shelter** — get out of wind and cold
                |2. **Remove wet clothing** — replace with dry layers
                |3. **Warm gradually** — blankets, body heat, warm (not hot) drinks
                |4. **Insulate from the ground** — place blankets or padding underneath
                |5. **Focus on the core** — warm chest, neck, head, and groin first
                |⚠️ **Do NOT** rub the skin or use direct heat (fire, hot water)
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Move to shelter** — get the person out of the cold, wind, and wet conditions. If no shelter is available, shield them from the wind.
                |2. **Remove wet clothing** gently — replace with dry, warm layers. Handle the person **gently** — rough movement can trigger cardiac arrest in severe hypothermia.
                |3. **Warm the person gradually:**
                |   - Wrap in blankets, sleeping bags, or dry clothing.
                |   - Use **body heat** — another person can lie next to them under a blanket (skin-to-skin if possible).
                |   - Give **warm (not hot) sweet drinks** if the person is conscious and can swallow. No alcohol.
                |   - Apply **warm compresses** (warm water bottles wrapped in cloth) to the chest, neck, and groin.
                |4. **Insulate from the ground** — cold ground rapidly drains body heat. Place blankets, sleeping pads, backpacks, or branches underneath.
                |5. **Warm the core first** — chest, neck, head, and groin. Do NOT focus on warming the extremities first, as this can push cold blood to the heart and cause cardiac arrest.
                |6. **Signs of MILD hypothermia:** intense shivering, cold/pale skin, numbness, poor coordination, slurred speech.
                |7. **Signs of SEVERE hypothermia (life-threatening):**
                |   - Shivering **stops** (a dangerous sign)
                |   - Extreme confusion, drowsiness, or unconsciousness
                |   - Slow, weak pulse
                |   - Slow, shallow breathing
                |   - Rigid muscles
                |8. **Rewarming techniques:**
                |   - **Passive rewarming:** Insulation and shelter (for mild cases).
                |   - **Active external rewarming:** Warm compresses on core areas.
                |   - Severe hypothermia requires **medical-grade rewarming** — keep the person warm and transport to help.
                |
                |⚠️ **Do NOT** rub or massage the skin — this can cause tissue damage and push cold blood to the core.
                |⚠️ **Do NOT** apply direct heat (fire, heating pads, hot water) — risk of burns on numb skin.
                |⚠️ **Do NOT** give alcohol — it dilates blood vessels and increases heat loss.
                |⚠️ **Do NOT** place the person in a hot bath — rapid rewarming can cause cardiac arrest.
                |⚠️ Handle a severely hypothermic person **very gently** — their heart is extremely sensitive.
            """.trimMargin().trim(),
            offlinePriorityLevel = 2
        ),

        EmergencyProtocol(
            id = "surv_water_purification",
            category = EmergencyCategory.SURVIVAL,
            title = "Water Purification",
            triggerKeywords = listOf(
                "water purif", "clean water", "drink water",
                "safe water", "boil water", "filter water"
            ),
            shortInstructions = """
                |1. **Boil** — bring to rolling boil for **1 minute** (3 min above 2000m altitude)
                |2. **Bleach** — 2 drops unscented bleach per liter, stir, **wait 30 minutes**
                |3. **Solar** — clear bottle in direct sunlight for **6 hours** (2 days if cloudy)
                |4. **Filter** — layer gravel → sand → charcoal in a container, pour water through
                |⚠️ **Always filter visible particles** before purifying
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Pre-filter first:** Always remove visible particles, debris, and sediment before purification. Use a cloth, coffee filter, or let water settle and pour off the clear top.
                |2. **Method 1 — Boiling (most reliable):**
                |   - Bring water to a **rolling boil** for at least **1 minute**.
                |   - At altitudes above **2,000 meters (6,500 ft)**, boil for **3 minutes**.
                |   - Let it cool naturally. Do not add ice.
                |3. **Method 2 — Chemical (bleach):**
                |   - Use **plain, unscented household bleach** (5–6% sodium hypochlorite).
                |   - Add **2 drops per liter** (8 drops per gallon) of clear water.
                |   - For cloudy water, use **4 drops per liter**.
                |   - Stir and **wait 30 minutes**. Water should have a slight chlorine smell.
                |   - If no chlorine smell, repeat the dose and wait another 15 minutes.
                |4. **Method 3 — Iodine tablets:**
                |   - Follow the dosage on the package (typically 1–2 tablets per liter).
                |   - Wait **30 minutes** before drinking (longer for cold water).
                |   - ⚠️ Not recommended for pregnant women or people with thyroid conditions.
                |5. **Method 4 — Solar disinfection (SODIS):**
                |   - Fill a **clear PET plastic bottle** (not colored) with pre-filtered water.
                |   - Place in **direct sunlight** for at least **6 hours** (or **2 full days** if cloudy).
                |   - UV rays and heat kill pathogens. Works best with bottles laid on a reflective surface.
                |6. **Method 5 — Improvised gravel-sand-charcoal filter:**
                |   - Use a container with a hole in the bottom (cut bottle).
                |   - Layer from bottom to top: **small gravel → fine sand → crushed charcoal → fine sand → gravel**.
                |   - Pour water through slowly. Collect the filtered water.
                |   - ⚠️ This removes sediment and some contaminants but does NOT reliably kill bacteria/viruses. **Boil or treat the filtered water** afterward.
                |7. **Method 6 — UV purification:**
                |   - If you have a UV water purifier (e.g., SteriPEN), stir in clear water as directed.
                |   - Typically takes 60–90 seconds per liter.
                |8. **Signs of contaminated water:** unusual color, odor, foam, or oily surface. Avoid water near industrial areas, animal waste, or stagnant pools if possible.
                |
                |⚠️ **No single improvised filter guarantees safety** — always combine filtering with boiling or chemical treatment.
                |⚠️ **Do NOT** drink seawater — it accelerates dehydration.
            """.trimMargin().trim(),
            offlinePriorityLevel = 3
        ),

        // ── MENTAL HEALTH ──────────────────────────────────────────

        EmergencyProtocol(
            id = "mh_panic",
            category = EmergencyCategory.MENTAL_HEALTH,
            title = "Panic & Anxiety Stabilization",
            triggerKeywords = listOf(
                "panic", "anxiety", "scared", "terrified",
                "can't calm", "stress", "overwhelm", "fear"
            ),
            shortInstructions = """
                |1. **STOP. You are safe right now.** Read this slowly.
                |2. **Breathe: 4-7-8** — inhale 4 sec, hold 7 sec, exhale 8 sec. Repeat 3 times.
                |3. **Ground yourself (5 senses):** Name **5** things you see, **4** you hear, **3** you touch, **2** you smell, **1** you taste
                |4. **Focus on ONE task** — just the next small thing you need to do
                |5. **Repeat:** "I can handle this moment. Just this one."
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Recognize what is happening:** You are experiencing a panic or anxiety response. It is your body's alarm system — it is **not dangerous**, even though it feels overwhelming. It WILL pass.
                |2. **4-7-8 Breathing technique:**
                |   - **Inhale** through your nose for **4 seconds**.
                |   - **Hold** your breath for **7 seconds**.
                |   - **Exhale** slowly through your mouth for **8 seconds**.
                |   - Repeat **3–4 times**. This activates your body's calming system.
                |3. **Box Breathing (alternative):**
                |   - **Inhale** for 4 seconds.
                |   - **Hold** for 4 seconds.
                |   - **Exhale** for 4 seconds.
                |   - **Hold** for 4 seconds.
                |   - Repeat **4–6 times**. Used by military and first responders under extreme stress.
                |4. **5-4-3-2-1 Grounding exercise:**
                |   - **5 things you can SEE** — look around and name them out loud or in your head. Be specific (e.g., "a crack in the wall" not just "wall").
                |   - **4 things you can HEAR** — listen carefully. Even silence has sounds.
                |   - **3 things you can TOUCH** — feel textures. Press your feet into the ground.
                |   - **2 things you can SMELL** — breathe in deeply. Smell your clothes, the air, the ground.
                |   - **1 thing you can TASTE** — even if it's just the inside of your mouth.
                |5. **Physical grounding:**
                |   - Press your feet firmly into the ground.
                |   - Hold something cold (water bottle, metal object).
                |   - Clench and release your fists slowly, 5 times.
                |6. **Positive self-talk:**
                |   - "I am safe right now."
                |   - "This feeling will pass. It always does."
                |   - "I can handle this moment. Just this one."
                |   - "I have survived hard things before."
                |7. **Focus on ONE small task** — just the very next thing. Not the whole situation. One step.
                |8. **Helping others who are panicking:**
                |   - Speak slowly, calmly, and clearly.
                |   - Make eye contact. Use their name.
                |   - Guide them through breathing: "Breathe with me. In... hold... out..."
                |   - Do NOT say "calm down" — instead say "I'm here with you. You're safe."
                |   - Give them a simple task to focus on.
                |
                |⚠️ Panic attacks typically peak within **10 minutes** and subside within **20–30 minutes**.
                |⚠️ If panic is accompanied by chest pain, arm numbness, or jaw pain, treat as a possible heart attack and seek medical help.
            """.trimMargin().trim(),
            offlinePriorityLevel = 2
        ),

        // ── RESCUE ─────────────────────────────────────────────────

        EmergencyProtocol(
            id = "resc_evacuation",
            category = EmergencyCategory.RESCUE,
            title = "Evacuation Guidance",
            triggerKeywords = listOf(
                "evacuate", "evacuation", "escape", "leave", "flee", "get out"
            ),
            shortInstructions = """
                |1. **Gather essentials:** water, phone, ID, medications, flashlight
                |2. **Use SOS broadcast** in ECHO-NET to alert nearby devices
                |3. **Move to high ground** (flood) or **away from structures** (earthquake)
                |4. **Travel in daylight** if possible — conserve energy at night
                |5. **Stay together** — do NOT separate your group
                |⚠️ **Leave NOW if immediate danger** — possessions can be replaced, you cannot
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Assess the threat:**
                |   - Determine the type of disaster (flood, earthquake, fire, storm, etc.).
                |   - Decide: **evacuate immediately** or **shelter in place**?
                |   - If in doubt, **evacuate** — it is better to leave too early than too late.
                |2. **Gather essential items (if time allows):**
                |   - ✅ Water (as much as you can carry)
                |   - ✅ Phone and charger/power bank
                |   - ✅ Identification documents
                |   - ✅ Medications (prescriptions, first-aid supplies)
                |   - ✅ Flashlight and extra batteries
                |   - ✅ Warm clothing / rain protection
                |   - ✅ Non-perishable food
                |   - ✅ Cash (ATMs may be down)
                |   - ✅ Whistle and signal mirror
                |3. **Use SOS broadcast** in ECHO-NET:
                |   - Go to the SOS tab and broadcast your location and situation.
                |   - This alerts other ECHO-NET devices via mesh network, even without internet.
                |4. **Route planning:**
                |   - Choose the **safest known route**, not necessarily the shortest.
                |   - Avoid low-lying areas (flood risk), damaged bridges, and unstable structures.
                |   - If roads are blocked, identify **alternative paths** (trails, open fields).
                |   - Head toward **high ground** for floods, **open areas** for earthquakes, **upwind** for fires/chemical hazards.
                |5. **Travel in daylight** whenever possible:
                |   - Conserve energy during nighttime hours.
                |   - If you must travel at night, use a flashlight and move slowly.
                |6. **Group communication:**
                |   - Designate a **meeting point** in case the group is separated.
                |   - Use ECHO-NET's mesh messaging to stay in contact.
                |   - Assign a **buddy system** — everyone is responsible for one other person.
                |   - Do a **headcount** every time you stop or change direction.
                |7. **Leave clear signs** of your direction if others may follow.
                |
                |⚠️ **Do NOT re-enter** a damaged building for possessions.
                |⚠️ **Do NOT cross** flooded roads or streams — just 6 inches of fast water can knock you down.
                |⚠️ If trapped, **signal for help** (whistle, flashlight, SOS) rather than wandering.
            """.trimMargin().trim(),
            offlinePriorityLevel = 3
        ),

        EmergencyProtocol(
            id = "resc_sos",
            category = EmergencyCategory.RESCUE,
            title = "SOS Emergency Broadcast",
            triggerKeywords = listOf(
                "sos", "emergency signal", "call for help",
                "rescue", "send help", "broadcast"
            ),
            shortInstructions = """
                |1. **Go to the SOS tab** in ECHO-NET
                |2. **Select emergency type** (Medical, Trapped, Fire, etc.)
                |3. **Hold the SOS button** for 3 seconds to confirm
                |4. **Confirm broadcast** — your location and emergency type will be sent
                |5. **Stay near your device** — rescuers will follow the signal
                |⚠️ **Your message relays automatically** through nearby ECHO-NET mesh devices
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Open ECHO-NET** and navigate to the **SOS tab**.
                |2. **Select the emergency type** that best matches your situation:
                |   - 🏥 Medical Emergency
                |   - 🔥 Fire / Hazard
                |   - 🏚️ Trapped / Structural Collapse
                |   - 🌊 Flood / Water Rescue
                |   - 📍 Lost / Need Navigation
                |   - 🆘 General SOS
                |3. **Hold the SOS button** for **3 seconds** to prevent accidental activation, then **confirm** the broadcast.
                |4. **What data is sent in the SOS broadcast:**
                |   - Your **GPS coordinates** (latitude, longitude)
                |   - **Emergency type** you selected
                |   - **Timestamp** of the broadcast
                |   - Your **device identifier** (anonymous)
                |   - **Battery level** of your device
                |   - Optional: brief text message (if you add one)
                |5. **Mesh relay behavior:**
                |   - Your SOS is broadcast to **all ECHO-NET devices within range** via Wi-Fi Direct / Bluetooth mesh.
                |   - Each receiving device **automatically relays** the SOS to extend range.
                |   - If any device in the mesh has internet connectivity, the SOS is also forwarded to **emergency services and cloud servers**.
                |   - The relay operates **even if the receiving user doesn't interact** with their device.
                |6. **How rescuers receive the SOS:**
                |   - ECHO-NET devices display incoming SOS alerts with **distance and direction** to the sender.
                |   - Professional responders with ECHO-NET can see all active SOS signals on a map.
                |   - The signal includes enough data for rescuers to navigate directly to your position.
                |7. **After broadcasting:**
                |   - **Stay near your device** — your location is being tracked.
                |   - **Conserve battery** — reduce screen brightness, close unnecessary apps.
                |   - **Repeat broadcast** every 30 minutes if no response is received.
                |   - Use a **whistle or mirror** to signal rescuers who are nearby.
                |
                |⚠️ SOS works **without internet** — it uses device-to-device mesh networking.
                |⚠️ **Do NOT** move far from your broadcast location unless in immediate danger.
                |⚠️ Keep your phone **charged** as long as possible — your signal is your lifeline.
            """.trimMargin().trim(),
            offlinePriorityLevel = 3
        )
    )
}
