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
 * @property offlinePriorityLevel Priority ranking where 1 = critical/life-threatening, 2 = urgent, 3 = delayed.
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
 * Offline knowledge base containing verified emergency protocols.
 *
 * These protocols operate with **zero network connectivity** and **zero AI runtime dependencies**.
 * Standardized across the 12 core emergency conditions.
 */
object EmergencyProtocols {

    /**
     * Standardized list of all 12 core emergency protocols.
     */
    val ALL: List<EmergencyProtocol> = listOf(

        // 1. Severe Bleeding Control
        EmergencyProtocol(
            id = "med_bleeding",
            category = EmergencyCategory.MEDICAL,
            title = "Severe Bleeding Control",
            triggerKeywords = listOf(
                "bleed", "blood", "blood is flowing", "cut and blood", "hemorrh", "laceration", "wound", "deep cut", "arterial", "tourniquet"
            ),
            shortInstructions = """
                |1. **Direct pressure** — press firmly with clean cloth or hands immediately
                |2. **Do NOT remove soaked cloth** — stack more layers directly on top
                |3. **Elevate** limb above heart level (if no fracture)
                |4. **Tourniquet** — if bleeding won't stop on arm/leg, tie **2-3 inches above wound**, tighten until bleeding stops
                |5. **Mark time** — write exact time applied on skin or tourniquet
                |⚠️ **Do NOT** loosen tourniquet once applied
                |⚠️ **Do NOT** remove embedded objects — stabilize in place
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Safety & Protection:** Wear gloves or use plastic barriers to protect from blood-borne pathogens.
                |2. **Expose the wound:** Cut or remove clothing to identify the exact source of hemorrhage.
                |3. **Direct firm pressure:**
                |   - Place sterile gauze, clean cloth, or clothing over the wound.
                |   - Press with maximum manual pressure using palm or fingers directly over the bleeding vessel.
                |   - Maintain constant, uninterrupted pressure for at least **10–15 minutes** without peeking.
                |4. **Layer dressings:** If blood soaks through, add new dressings on top without removing the original layers.
                |5. **Arterial tourniquet application (limbs only):**
                |   - Use a commercial windlass tourniquet or a wide strip of cloth (at least 2 inches wide) with a rigid stick.
                |   - Place **2–3 inches proximal to the wound** (between wound and heart), never over a joint.
                |   - Twist windlass until bright red pulsing bleeding ceases and distal pulse vanishes.
                |   - Secure windlass and write the application time (e.g., "TK 14:32") clearly on casualty's forehead.
                |   - ⚠️ NEVER apply tourniquet to neck, chest, or abdomen.
                |   - ⚠️ NEVER loosen a tourniquet once placed — only trained surgical staff should remove it.
                |6. **Impalement:** Do not withdraw penetrating objects (knives, rebar, glass). Pack bulky dressings around object to secure it.
                |7. **Shock prevention:** Lay casualty supine, elevate legs if no pelvic trauma, and insulate against hypothermia.
            """.trimMargin().trim(),
            offlinePriorityLevel = 1
        ),

        // 2. CPR (Cardiopulmonary Resuscitation)
        EmergencyProtocol(
            id = "med_cpr",
            category = EmergencyCategory.MEDICAL,
            title = "CPR (Cardiopulmonary Resuscitation)",
            triggerKeywords = listOf(
                "cpr", "heart stop", "not breathing", "cardiac", "no pulse", "chest compression", "cardiac arrest", "resuscitat", "resuscitation"
            ),
            shortInstructions = """
                |1. **Check response** — tap shoulders, shout "Can you hear me?"
                |2. **Broadcast SOS** / Call emergency assistance
                |3. **Open airway** — tilt head back, lift chin
                |4. **30 chest compressions** — center of chest, **hard & fast**, **100-120 bpm**, 2 inches deep
                |5. **2 rescue breaths** — pinch nose, seal mouth, 1 second each
                |6. **Repeat 30:2** cycle without stopping
                |⚠️ **Continuous hands-only CPR** if untrained in rescue breaths
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Assess responsiveness:** Tap both shoulders firmly. Shout loudly near ears. Look for movement.
                |2. **Call for help / SOS:** Activate ECHO-NET Emergency SOS immediately.
                |3. **Position casualty:** Lay flat on a firm, level surface.
                |4. **Open airway:** Perform head-tilt / chin-lift maneuver (or jaw-thrust if cervical spine injury suspected).
                |5. **Check respiration:** Look, listen, and feel for no more than 10 seconds. Agonal gasping is NOT breathing.
                |6. **Chest Compressions:**
                |   - Heel of one hand on lower half of sternum; interlace second hand on top.
                |   - Arms straight, shoulders vertically above hands.
                |   - Compress at rate of **100–120 per minute**, at least **2 inches (5 cm)** deep.
                |   - Allow complete chest recoil between compressions; do not lean.
                |7. **Rescue Breaths:**
                |   - Pinch nostrils closed, seal mouth completely, blow for 1 second until chest visibly rises.
                |   - Deliver 2 breaths with < 10 seconds total interruption.
                |8. **Pediatric modifications:**
                |   - Child (1–8 yrs): Use 1 or 2 hands, 2 inches depth.
                |   - Infant (< 1 yr): Use 2 fingers on sternum below nipple line, 1.5 inches depth. Cover nose and mouth for breaths.
                |9. **Continue CPR until:**
                |   - Casualty shows definite signs of life (breathing, coughing).
                |   - AED becomes available and prompts analysis.
                |   - Professional responders relieve you.
                |   - You are completely physically exhausted.
            """.trimMargin().trim(),
            offlinePriorityLevel = 1
        ),

        // 3. Burn Care & Thermal Injury
        EmergencyProtocol(
            id = "med_burns",
            category = EmergencyCategory.MEDICAL,
            title = "Burn Care & Thermal Injury",
            triggerKeywords = listOf(
                "burn", "scald", "thermal", "fire burn", "chemical burn", "electrical burn", "blister"
            ),
            shortInstructions = """
                |1. **Extinguish & remove** from heat source
                |2. **Cool with running water** for **10-20 minutes** — start immediately
                |3. **Remove rings/watches/belts** before swelling occurs
                |4. **Cover loosely** with sterile non-stick dressing or clean plastic wrap
                |⚠️ **Do NOT** apply ice, butter, oil, toothpaste, or ointments
                |⚠️ **Do NOT** burst blisters
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Immediate Safety:** Stop burning process (Stop, Drop, and Roll). Remove victim from thermal contact.
                |2. **Active Cooling:**
                |   - Irrigate with clean, cool running water (15–25°C) for a minimum of **20 minutes**.
                |   - ⚠️ Never use ice, freezing water, or ice packs — causes vasoconstriction and tissue ischemia.
                |3. **Constriction Removal:** Gently take off rings, bracelets, watches, and tight clothing before edema develops. Do NOT pull away clothing adhered to charred skin.
                |4. **Classification:**
                |   - Superficial (1st degree): Erythema and pain. No blisters.
                |   - Partial thickness (2nd degree): Blisters, severe pain, weeping skin.
                |   - Full thickness (3rd degree): Leathery white, brown, or charred appearance. Insensate center.
                |5. **Covering:**
                |   - Apply sterile non-adherent dressing, clean linen, or plastic cling film layered longitudinally (never wrapped circumferentially).
                |   - Keep casualty warm with dry blankets over non-burned areas to prevent hypothermia.
                |6. **Chemical Burns:**
                |   - Brush off dry powder before flushing. Flush with copious water for 20–30 minutes. Do not attempt acid/base neutralization.
                |7. **Electrical Burns:**
                |   - Ensure power is cut off before touching victim. Watch for exit wounds and cardiac dysrhythmias.
            """.trimMargin().trim(),
            offlinePriorityLevel = 2
        ),

        // 4. Fractures & Splinting
        EmergencyProtocol(
            id = "med_fracture",
            category = EmergencyCategory.MEDICAL,
            title = "Fractures & Splinting",
            triggerKeywords = listOf(
                "fracture", "broken bone", "possible broken bone", "broken arm", "broken leg", "bone break", "splint", "dislocation", "deformity", "bone snap"
            ),
            shortInstructions = """
                |1. **Do NOT move** limb or try to straighten bone
                |2. **Immobilize** in position found using rigid splint (wood, rolled paper, metal)
                |3. **Pad the splint** with soft cloth for comfort
                |4. **Secure splint** extending past joints above and below fracture
                |5. **Check circulation** — ensure fingers/toes remain warm and pink
                |⚠️ **Do NOT** push exposed bone back into open wound
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Assessment:** Look for unnatural deformity, bone grating (crepitus), severe swelling, and inability to bear weight.
                |2. **Neurovascular check (Before & After splinting):**
                |   - Pulse: Check distal pulses (radial for arm, dorsalis pedis for leg).
                |   - Motor: Can casualty wiggle fingers or toes?
                |   - Sensory: Can casualty feel light touch on distal digits?
                |3. **Open (Compound) Fractures:**
                |   - ⚠️ NEVER push bone ends back inside.
                |   - Cover exposed bone with moist sterile dressing or clean cloth.
                |   - Control bleeding with gentle direct pressure around the bone.
                |4. **Splinting Rules:**
                |   - Splint the limb in the position it was discovered. Do not attempt reduction or alignment.
                |   - Splint must immobilize the joint **above** and the joint **below** the fracture site.
                |   - Pad rigid splints (sticks, cardboard, boards) generously with towels or clothing.
                |   - Fasten securely with cloth strips, cravats, or tape. Avoid tying directly over the fracture.
                |5. **Post-splint care:** Recheck distal pulse and warmth. If fingers/toes become cold, blue, or numb, loosen bindings immediately.
                |6. **Elevation & Cold:** Elevate limb above heart level (if closed) and apply wrapped cold packs (20 min on, 20 min off).
            """.trimMargin().trim(),
            offlinePriorityLevel = 2
        ),

        // 5. Choking Response
        EmergencyProtocol(
            id = "med_choking",
            category = EmergencyCategory.MEDICAL,
            title = "Choking Response (Heimlich)",
            triggerKeywords = listOf(
                "choking", "choke", "can't breathe", "airway blocked", "heimlich", "foreign body"
            ),
            shortInstructions = """
                |1. **Ask** "Are you choking?" — act immediately if unable to speak, cough, or breathe
                |2. **5 Back blows** — lean person forward, strike firmly between shoulder blades with heel of hand
                |3. **5 Abdominal thrusts (Heimlich)** — stand behind, fist above navel, pull inward and upward
                |4. **Repeat 5:5 cycle** until object is expelled
                |5. If casualty collapses unconscious: lower to ground and begin **CPR**
                |⚠️ **Do NOT** perform blind finger sweeps
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Severity Recognition:**
                |   - Mild: Casualty can cough forcefully and speak. Action: Encourage continued coughing; do NOT interfere.
                |   - Severe: Clutching throat (universal sign), silent cough, cyanosis (blue lips/skin), inability to vocalize.
                |2. **Conscious Adult / Child (> 1 yr):**
                |   - **5 Back Blows:** Stand to side and slightly behind. Support chest with one hand, bend victim forward. Deliver 5 sharp blows between shoulder blades with heel of hand.
                |   - **5 Abdominal Thrusts (Heimlich):** Stand behind, wrap arms around waist. Make fist with thumb side against abdomen, slightly above navel and below xiphoid process. Grasp fist with other hand and pull sharply inward and upward.
                |   - Repeat 5 blows and 5 thrusts in succession.
                |3. **Obese or Pregnant Casualties:**
                |   - Place hands around center of chest (sternum) and perform rapid backward **chest thrusts** instead of abdominal thrusts.
                |4. **Infant Choking (< 1 yr):**
                |   - Lay infant prone along forearm, head lower than chest, supporting jaw.
                |   - Deliver **5 back blows** between shoulder blades.
                |   - Turn infant supine on forearm; deliver **5 chest thrusts** using 2 fingers on lower sternum.
                |   - ⚠️ NEVER use abdominal thrusts on infants.
                |5. **Unconscious Choking Victim:**
                |   - Ease casualty gently to the ground.
                |   - Call/Broadcast SOS.
                |   - Begin CPR: 30 compressions. Look in mouth before rescue breaths; remove object ONLY if clearly visible.
            """.trimMargin().trim(),
            offlinePriorityLevel = 1
        ),

        // 6. Shock Management
        EmergencyProtocol(
            id = "med_shock",
            category = EmergencyCategory.MEDICAL,
            title = "Shock Management",
            triggerKeywords = listOf(
                "shock", "pale", "cold sweat", "clammy", "rapid pulse", "weak pulse", "faint", "hypovolemic"
            ),
            shortInstructions = """
                |1. **Lay flat on back** immediately
                |2. **Elevate legs 12 inches** (unless head, neck, spine, or pelvis injured)
                |3. **Keep warm** — wrap in blankets/coats, insulate from cold ground
                |4. **Control bleeding** — check for hidden hemorrhage
                |5. **Loosen tight clothing** around neck, chest, and waist
                |⚠️ **Do NOT** give food, water, or oral fluids
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Clinical Recognition:** Pale, ashen, cool, clammy skin; rapid and weak thready pulse; rapid shallow breathing; anxiety, dizziness, altered consciousness.
                |2. **Underlying Causes:**
                |   - Hypovolemic (hemorrhage or severe dehydration)
                |   - Anaphylactic (severe allergic reaction with airway compromise)
                |   - Cardiogenic (myocardial infarction / heart failure)
                |   - Septic or Neurogenic (spinal shock)
                |3. **Positioning:**
                |   - Place casualty supine (flat on back).
                |   - Elevate legs 8–12 inches (20–30 cm) to restore venous return to vital organs.
                |   - ⚠️ Do NOT elevate legs if casualty has pelvic fracture, spinal trauma, or leg fracture.
                |   - If casualty is vomiting or having difficulty managing airway, place in **recovery position** on side.
                |4. **Thermal Regulation:**
                |   - Hypothermia severely impairs blood clotting and worsens shock mortality.
                |   - Cover with thermal blankets, space blankets, or sleeping bags. Insulate underneath the casualty.
                |5. **Oxygenation:** Ensure open airway. Administer supplemental oxygen if trained and available.
                |6. **Zero Oral Intake:**
                |   - ⚠️ Never give liquids or food. Depressed gastrointestinal motility leads to aspiration vomiting, and emergency anesthesia may be required.
                |7. **Monitoring:** Recheck radial pulse, respiratory rate, and consciousness level every 3 minutes.
            """.trimMargin().trim(),
            offlinePriorityLevel = 1
        ),

        // 7. Hypothermia & Cold Exposure
        EmergencyProtocol(
            id = "med_hypothermia",
            category = EmergencyCategory.SURVIVAL,
            title = "Hypothermia & Cold Exposure",
            triggerKeywords = listOf(
                "hypothermia", "freezing", "cold exposure", "frostbite", "shivering", "numbness", "cold injury"
            ),
            shortInstructions = """
                |1. **Move to shelter** — get out of wind, rain, and snow
                |2. **Remove wet clothing** — replace with dry insulating layers
                |3. **Insulate from ground** — place padding/blankets beneath body
                |4. **Warm the core first** — blankets, body heat, warm packs on chest, neck, and groin
                |5. **Gentle handling** — rough movements can cause fatal heart arrhythmia
                |⚠️ **Do NOT** rub frostbitten skin or use direct hot water/fire
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Assess Severity:**
                |   - Mild (32–35°C): Shivering vigorously, slurred speech, clumsy hands, alert.
                |   - Severe (<32°C): Shivering STOPS (critical warning sign), muscle rigidity, confusion, slow pulse, unconsciousness.
                |2. **Shelter & Insulation:**
                |   - Shield from convective heat loss (wind) and conductive heat loss (ground).
                |   - Place sleeping pads, backpacks, or dry foliage under casualty.
                |3. **Dry Clothing:**
                |   - Cut or gently remove wet garments. Layer dry wool, fleece, or down garments.
                |   - Wrap with windproof/waterproof vapor barrier (tarp, emergency foil blanket).
                |4. **Gentle Handling Principle:**
                |   - The cold myocardium (heart muscle) is extremely irritable. Rough jarring or sudden movement can precipitate ventricular fibrillation.
                |   - Keep casualty horizontal.
                |5. **Active Rewarming (Core First):**
                |   - Apply warm compresses (bottles of warm water wrapped in towels) to armpits, groin, neck, and chest.
                |   - ⚠️ NEVER rewarm limbs first — this causes peripheral vasodilation and dumps cold, acidic blood back to the heart (rewarming shock).
                |   - ⚠️ NEVER rub snow on frostbite or massage numb skin.
                |6. **Fluids:**
                |   - Warm sweet liquids only if casualty is completely conscious and swallowing normally.
                |   - ⚠️ Absolutely NO alcohol or caffeine.
            """.trimMargin().trim(),
            offlinePriorityLevel = 2
        ),

        // 8. Heatstroke & Severe Hyperthermia
        EmergencyProtocol(
            id = "med_heatstroke",
            category = EmergencyCategory.MEDICAL,
            title = "Heatstroke & Severe Hyperthermia",
            triggerKeywords = listOf(
                "heatstroke", "heat stroke", "hyperthermia", "sunstroke", "heat collapse", "overheating"
            ),
            shortInstructions = """
                |1. **Emergency: Act NOW** — Heatstroke is life-threatening
                |2. **Move to shade** or cool environment immediately
                |3. **Rapid whole-body cooling** — douse with cool water and fan vigorously
                |4. **Ice/cold packs** — apply to neck, armpits, and groin
                |5. **Elevate feet slightly** if conscious
                |⚠️ **Do NOT** give aspirin, paracetamol, or acetaminophen
                |⚠️ **Do NOT** give fluids if vomiting or confused
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Distinguish Heat Exhaustion vs Heatstroke:**
                |   - Heat Exhaustion: Heavy sweating, pale clammy skin, weakness, normal mental status.
                |   - Heatstroke (Life Threatening): Core body temp > 40°C (104°F), altered mental status, confusion, irrational behavior, delirium, seizures, or coma. Skin may be hot and dry OR sweaty.
                |2. **Rapid Active Cooling (Primary Objective):**
                |   - Cool first, transport second. Every minute of hyperthermia worsens permanent organ/brain damage.
                |   - Immersion in cold water is most effective if available and airway can be protected.
                |   - Evaporative cooling: Strip clothing, continuously douse entire body with cool water while fanning vigorously with cardboard or fan.
                |3. **Targeted Cold Packs:**
                |   - Place ice packs or cold water bottles wrapped in cloth over large superficial arteries: bilateral neck (carotids), axillae (armpits), and groin (femorals).
                |4. **Cooling Endpoint:** Stop aggressive cooling when casualty reaches 38.5°C (101°F) to avoid overshoot hypothermia and shivering.
                |5. **Contraindicated Medications:**
                |   - ⚠️ Do NOT administer antipyretics (acetaminophen, ibuprofen, aspirin) — heatstroke is thermoregulatory failure, not an infectious fever reset. Antipyretics exacerbate liver and kidney injury.
                |6. **Airway & Seizure Preparedness:** Position in recovery position if responsiveness declines. Be prepared to protect airway during convulsions.
            """.trimMargin().trim(),
            offlinePriorityLevel = 1
        ),

        // 9. Seizures & Convulsions
        EmergencyProtocol(
            id = "med_seizures",
            category = EmergencyCategory.MEDICAL,
            title = "Seizures & Convulsions",
            triggerKeywords = listOf(
                "seizure", "convulsion", "epilepsy", "epileptic fit", "jerking", "shaking violently", "postictal"
            ),
            shortInstructions = """
                |1. **Protect from injury** — clear hard, sharp, or hot objects away
                |2. **Cushion head** with folded jacket or soft cloth
                |3. **Time the seizure** — note exact duration
                |4. **Turn onto side** (recovery position) once convulsions stop
                |⚠️ **Do NOT** restrain casualty or hold them down
                |⚠️ **Do NOT** put anything in their mouth
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **During the Active Seizure (Tonic-Clonic Phase):**
                |   - Ease the person to the floor if seated or standing.
                |   - Clear the surrounding perimeter of furniture, sharp objects, and hazards.
                |   - Place a soft cushion, rolled garment, or pillow under the casualty's head to prevent skull trauma.
                |   - Loosen tight neckwear (ties, scarves, buttoned collars) to facilitate breathing.
                |2. **Critical Contraindications:**
                |   - ⚠️ NEVER restrain the person's limbs or attempt to stop muscle spasms. Doing so can cause bone fractures or torn ligaments.
                |   - ⚠️ NEVER force any object (fingers, spoons, tongue depressors) into the casualty's mouth. Teeth can shatter, and people do not swallow their tongues.
                |3. **Time the Seizure:**
                |   - Start a timer or look at your watch.
                |   - A seizure lasting longer than **5 minutes**, or multiple seizures occurring without the casualty regaining consciousness between them, is **Status Epilepticus** (an immediate medical emergency requiring SOS).
                |4. **Postictal Phase (After Jerking Stops):**
                |   - Gently roll casualty into the **recovery position** (on their side) to allow saliva and vomitus to drain from mouth.
                |   - Wipe away oral secretions.
                |   - Monitor breathing continuously.
                |   - The casualty will often be sleepy, confused, or uncommunicative for 15–60 minutes. Provide calm, reassuring presence.
                |5. **When to broadcast SOS:**
                |   - Seizure lasts > 5 minutes
                |   - First-time seizure
                |   - Casualty is pregnant, diabetic, or injured in fall
                |   - Breathing does not normalize after seizure ends
            """.trimMargin().trim(),
            offlinePriorityLevel = 2
        ),

        // 10. Snakebite & Envenomation
        EmergencyProtocol(
            id = "med_snakebite",
            category = EmergencyCategory.MEDICAL,
            title = "Snakebite & Envenomation",
            triggerKeywords = listOf(
                "snakebite", "snake bite", "venom", "fang marks", "envenom", "viper", "cobra", "snake"
            ),
            shortInstructions = """
                |1. **Move to safety** — away from snake; keep casualty completely STILL
                |2. **Immobilize limb** at or slightly below heart level
                |3. **Remove rings, watches, and tight clothing** before swelling starts
                |4. **Clean and cover** wound loosely with clean dry cloth
                |⚠️ **Do NOT** cut wound or attempt to suck out venom
                |⚠️ **Do NOT** apply tourniquet or ice
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Immediate Calm & Immobilization:**
                |   - Ensure safety from snake. Do NOT try to catch or kill the snake. Take a photo from a safe distance if possible.
                |   - Keep the casualty sitting or lying completely still. Physical activity accelerates lymphatic circulation and systemic venom distribution.
                |2. **Remove Constrictive Items:**
                |   - Immediately remove rings, bracelets, watches, anklets, and shoes from the affected limb before acute swelling develops.
                |3. **Limb Positioning:**
                |   - Maintain the bitten limb at a neutral level, at or slightly below heart height.
                |   - Splint the limb to restrict movement.
                |4. **Wound Care:**
                |   - Gently cleanse bite area with soap and water or antiseptic wipe. Cover with clean, dry, sterile dressing.
                |   - Mark the leading edge of swelling and redness with a pen and write the current time. Recheck every 15 minutes.
                |5. **Pressure Immobilization Technique (PIT) for Neurotoxic Venom (Elapids / Cobras / Mambas):**
                |   - If trained and dealing with neurotoxic snakes, wrap broad elastic bandage firmly from digits upward toward trunk (tension equivalent to a sprained ankle bandage: 40–70 mmHg). Splint the entire extremity.
                |   - ⚠️ Do NOT use PIT for cytotoxic viper bites where tissue necrosis occurs.
                |6. **Deadly Myths to Avoid:**
                |   - ⚠️ Do NOT make incisions or cuts across fang punctures.
                |   - ⚠️ Do NOT attempt oral or mechanical suction of venom.
                |   - ⚠️ Do NOT apply tight arterial tourniquets (causes ischemia and localized gangrene).
                |   - ⚠️ Do NOT apply ice or electric shocks.
                |7. **Evacuation:** Arrange urgent transport or broadcast ECHO-NET SOS for antivenom administration.
            """.trimMargin().trim(),
            offlinePriorityLevel = 1
        ),

        // 11. Head Trauma & Spinal Immobilization
        EmergencyProtocol(
            id = "med_head_spine",
            category = EmergencyCategory.MEDICAL,
            title = "Head Trauma & Spinal Immobilization",
            triggerKeywords = listOf(
                "head injury", "spinal", "neck injury", "back trauma", "concussion", "paralysis", "c-spine", "head trauma"
            ),
            shortInstructions = """
                |1. **Suspect spine injury** in any fall, crash, or blunt impact
                |2. **Do NOT move** casualty unless in direct imminent danger (fire/flood)
                |3. **Manual stabilization** — hold head and neck steady in neutral alignment with both hands
                |4. **Do NOT remove helmet** unless airway is completely obstructed
                |5. **Log-roll as a unit** if vomiting occurs
                |⚠️ **Never bend or twist** neck or back
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Mechanism of Injury (When to Suspect Spine Injury):**
                |   - High-velocity motor vehicle crash, ejection from vehicle.
                |   - Fall from height greater than victim's height (> 1–2 meters).
                |   - Diving into shallow water.
                |   - Blunt trauma to head, neck, or torso; helmet damage.
                |   - Casualty reports neck/back pain, numbness, tingling, or paralysis in extremities.
                |2. **Manual In-Line Stabilization:**
                |   - Kneel behind casualty's head. Place hands firmly on both sides of head over ears.
                |   - Hold head, neck, and torso in neutral alignment ("eyes looking straight forward").
                |   - Do not pull traction; simply immobilize and prevent flexion, extension, or rotation.
                |3. **Airway Management:**
                |   - If airway needs to be opened, perform **Jaw-Thrust maneuver WITHOUT head tilt**:
                |     Place index and middle fingers behind angles of lower jaw and push forward while thumbs open chin.
                |4. **Helmet Protocol:**
                |   - Leave motorcycle/sports helmet on unless it severely impedes airway management. Helmet removal requires 2 trained rescuers maintaining cervical alignment.
                |5. **Vomiting Management (Log-Roll):**
                |   - If casualty vomits, enlist 2–3 assistants.
                |   - Rescuer at the head coordinates the roll on a count of 3.
                |   - Roll the casualty's head, shoulders, torso, and pelvis simultaneously as one rigid straight log.
                |   - Clear airway, then return to neutral supine position.
                |6. **Signs of Basilar Skull Fracture (Critical Emergency):**
                |   - Clear cerebrospinal fluid (CSF) leaking from nose or ears.
                |   - Bruising behind ears (Battle sign) or around eyes (Raccoon eyes).
                |   - Unequal pupil sizes or severe confusion.
            """.trimMargin().trim(),
            offlinePriorityLevel = 1
        ),

        // 12. Disaster Evacuation & Shelter
        EmergencyProtocol(
            id = "resc_evacuation",
            category = EmergencyCategory.RESCUE,
            title = "Disaster Evacuation & Shelter",
            triggerKeywords = listOf(
                "evacuate", "evacuation", "escape", "evacuate area", "flee", "get out", "shelter in place", "disaster shelter"
            ),
            shortInstructions = """
                |1. **Gather essentials** — Go-Bag: water, emergency meds, phone, flashlight, ID, whistle
                |2. **Broadcast ECHO-NET SOS** to alert local mesh network
                |3. **Move to safety:** High ground for flood, open area for earthquake, upwind for fire
                |4. **Travel in daylight** when possible; keep group together
                |5. **Enforce buddy system** — headcount at every stop
                |⚠️ **Do NOT** cross moving water or enter damaged buildings
            """.trimMargin().trim(),
            detailedInstructions = """
                |1. **Immediate Threat Assessment:**
                |   - Identify the hazard: Flood, Wildfire, Earthquake, Severe Storm, Structural Collapse, or Hazardous Leak.
                |   - Decide: **Evacuate Immediately** vs **Shelter-in-Place**.
                |   - If building is structurally unstable or fire/water is rising: Evacuate immediately without delay. Possessions are replaceable; lives are not.
                |2. **Go-Bag Rapid Collection:**
                |   - 1 liter of water per person minimum.
                |   - Essential prescription medications for 3–7 days.
                |   - Mobile device with ECHO-NET, power bank, and cables.
                |   - Flashlight or headlamp, sturdy shoes, weather-appropriate clothing.
                |   - Government ID, emergency cash, whistle, and basic first-aid supplies.
                |3. **Route Navigation:**
                |   - Flood: Move to high ground immediately. Avoid riverbanks, culverts, and underpasses.
                |   - Wildfire / Gas Leak: Move **upwind and uphill** away from smoke and vapor plumes.
                |   - Earthquake: Move to open areas away from falling debris, power lines, glass facades, and brick chimneys.
                |   - ⚠️ NEVER drive or walk through flooded roadways — 6 inches of fast water knocks a human down; 12 inches sweeps a car away.
                |4. **Group Movement & Accountability:**
                |   - Assign every person a designated buddy. Pair stronger individuals with children or elderly.
                |   - Maintain constant line-of-sight communication.
                |   - Conduct verbal headcounts at every checkpoint.
                |5. **ECHO-NET Mesh Relay Coordination:**
                |   - Keep Bluetooth and Wi-Fi active to relay mesh packets between separated survivors and responder nodes.
                |   - Broadcast your evacuation status and route on the local mesh.
            """.trimMargin().trim(),
            offlinePriorityLevel = 3
        )
    )

    /**
     * Offline safe water purification guidance (per docs/AI_AND_TRIAGE.md Section 6 & 8).
     * Kept separate from [ALL] so core 12 emergency protocol count invariants remain preserved.
     */
    val SURVIVAL_WATER: EmergencyProtocol = EmergencyProtocol(
        id = "surv_water_purification",
        category = EmergencyCategory.SURVIVAL,
        title = "Safe Water Purification",
        triggerKeywords = listOf(
            "purify water", "water purification", "clean water", "boil water",
            "filter water", "disinfect water", "drinking water", "safe water"
        ),
        shortInstructions = """
            |1. **Pre-filter cloudy water** — let mud settle and pour through clean cloth or filter
            |2. **Rolling boil** — boil steadily for at least **1 minute** (3 minutes above 2,000 m)
            |3. **Chemical option (no fire)** — 2 drops unscented plain bleach per liter; wait 30 minutes
            |4. **Cool & cover** — store in a clean sealed container
            |⚠️ **Do NOT** drink water with fuel, chemical, or sewage odors even after boiling
        """.trimMargin().trim(),
        detailedInstructions = """
            |1. **Clarify / Filter:** Let sediment settle; strain through clean layered cloth or coffee filter.
            |2. **Heat Disinfection (Most Reliable):** Bring water to a full rolling boil for 1 full minute (3 minutes at elevations above 2,000 meters / 6,500 ft).
            |3. **Chemical Disinfection (If Boiling Unavailable):** Use plain, unscented household liquid chlorine bleach (5–9% sodium hypochlorite). Add 2 drops per liter (4 drops if slightly cloudy), stir thoroughly, and stand covered for 30 minutes.
            |4. **Safe Storage:** Allow to cool naturally and keep in clean sanitized containers with tight lids.
        """.trimMargin().trim(),
        offlinePriorityLevel = 3
    )
}
