package how.aasscc.meetingtimer

fun programme(student:Boolean):Plan {
    val p=mutableListOf<Part>()
    fun add(name:String,min:Int=0,counsel:Boolean=false){
        p.add(Part(name,min*60))
        if(counsel) p.add(Part("Counsel after "+name.substringBefore(" ·"),60))
    }
    add("Opening comments",1)
    add("1 · Treasures",10)
    add("2 · Spiritual Gems",10)
    add("3 · Bible reading",4,true)
    add("4 · Starting a conversation",3,true)
    add("5 · Following up",4,true)
    add(if(student) "6 · Making disciples" else "6 · Discussion",5,student)
    add("Ready")
    add("7 · Discussion",15)
    add("8 · Congregation Bible Study",30)
    add("Concluding comments",3)
    return Plan(if(student) "21–27 Dec 2026" else "14–20 Dec 2026",p,true)
}
