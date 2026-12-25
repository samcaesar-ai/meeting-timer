package how.aasscc.meetingtimer

import org.json.JSONArray
import org.json.JSONObject

internal fun parseSections(text:String, cumulative:Boolean):List<Part>? {
    val lines=text.lines().filter(String::isNotBlank)
    if(lines.size !in 1..100) return null
    var total=0
    return lines.map { line->
        val cells=line.trim().split(Regex("\\s+"),limit=2)
        if(cells.size!=2 || !validLabel(cells[1])) return null
        val n=duration(cells[0]) ?: return null
        val seconds=if(cumulative) n-total else n
        total+=seconds
        if(seconds<=0 || total>43200) return null
        Part(cells[1],seconds)
    }
}

// Proportional allocation with a one-second minimum and largest remainders.
// Fix any sub-second quotas first, then recompute the rest against the new pool.
internal fun Plan.rescale(target:Int, locked:Set<Int>):Plan? {
    if(meeting || target !in 1..43200 || parts.any{it.seconds<=0}) return null
    val result=parts.toMutableList()
    val free=parts.indices.filterNot { it in locked }.toMutableList()
    var budget=target-parts.indices.filter{it in locked}.sumOf{parts[it].seconds}
    if(free.isEmpty() || budget<free.size) return null
    while(free.isNotEmpty()){
        val weight=free.sumOf{parts[it].seconds}
        val numerators=free.associateWith{parts[it].seconds.toLong()*budget}
        val tiny=free.filter{numerators.getValue(it)<weight}
        if(tiny.isNotEmpty()){
            tiny.forEach{result[it]=parts[it].copy(seconds=1)}
            free.removeAll(tiny.toSet())
            budget-=tiny.size
            continue
        }
        free.forEach{
            val seconds=(numerators.getValue(it)/weight).toInt()
            result[it]=parts[it].copy(seconds=seconds)
            budget-=seconds
        }
        free.sortedByDescending{numerators.getValue(it)%weight}.take(budget).forEach{
            result[it]=result[it].copy(seconds=result[it].seconds+1)
        }
        break
    }
    return copy(parts=result)
}

internal fun validLabel(text:String)=text.isNotBlank() && text.length<=256 && text.none(Char::isISOControl)

// The optional catalogue field keeps the original plan format readable.
internal data class Talk(val plan:Plan,val catalogue:String=""){
    fun json():JSONObject=plan.encode().put("catalogue",catalogue)
    fun matches(query:String)=query.trim().split(Regex("\\s+")).all{
        (plan.name+" "+catalogue).contains(it,ignoreCase=true)
    }
}

internal fun talkBundle(talks:List<Talk>):String=JSONObject().put("format","meeting-timer-plans-v1")
    .put("plans",JSONArray().apply{talks.forEach{put(it.json())}}).toString()

internal fun parseBundle(text:String):List<Talk> {
    val data=JSONObject(text)
    require(data.get("format")=="meeting-timer-plans-v1")
    val plans=data.getJSONArray("plans")
    require(plans.length() in 1..500)
    val seen=mutableSetOf<String>()
    var count=0
    return List(plans.length()){ i->
        val obj=plans.getJSONObject(i)
        require(obj.get("meeting")==false)
        val name=(obj.get("name") as String).trim()
        val catalogue=if(obj.has("catalogue")) (obj.get("catalogue") as String).trim() else ""
        require(validLabel(name) && seen.add(name) && (catalogue.isEmpty() || validLabel(catalogue)))
        val raw=obj.getJSONArray("parts")
        count+=raw.length()
        require(raw.length() in 1..100 && count<=5000)
        val parts=List(raw.length()){ j->
            val item=raw.getJSONArray(j)
            val label=(item.get(0) as String).trim()
            val seconds=item.get(1) as Int
            require(item.length()==2 && validLabel(label) && seconds in 1..43200)
            Part(label,seconds)
        }
        require(parts.sumOf{it.seconds}<=43200)
        Talk(Plan(name,parts),catalogue)
    }
}
