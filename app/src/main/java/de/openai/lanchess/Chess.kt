package de.openai.lanchess

/**
 * Compact rules engine: legal move filtering includes check, castling, en-passant and promotion.
 * Coordinates are row-major from a8 (0) to h1 (63).
 */
class Chess(fen: String = START_FEN) {
    companion object {
        const val START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        fun index(square: String): Int {
            if (square.length != 2) return -1
            val file = square[0] - 'a'; val rank = square[1] - '1'
            if (file !in 0..7 || rank !in 0..7) return -1
            return (7-rank)*8+file
        }
        fun algebraic(i: Int) = "${'a' + i%8}${'8' - i/8}"
    }
    private var b = CharArray(64) { '.' }
    var turn = "WHITE"
        private set
    private var castle = "KQkq"
    private var ep = -1
    private var half = 0
    private var full = 1
    private var last: String? = null
    private val repetitions = mutableMapOf<String,Int>()
    init { load(fen) }

    private fun load(f: String) {
        val p = f.trim().split(Regex("\\s+"))
        require(p.size >= 4) { "Ungültige FEN" }
        var i=0
        p[0].split("/").forEach { row ->
            row.forEach { ch -> if (ch.isDigit()) repeat(ch.digitToInt()) { b[i++]='.' } else { require(i<64); b[i++]=ch } }
        }
        require(i==64) { "Ungültiges Brett in FEN" }
        turn = if (p[1]=="w") "WHITE" else "BLACK"
        castle = p[2]; ep = if (p[3]=="-") -1 else index(p[3])
        half = p.getOrNull(4)?.toIntOrNull() ?: 0; full = p.getOrNull(5)?.toIntOrNull() ?: 1
        repetitions.clear()
    }
    fun fen(): String {
        val rows=(0..7).map { r ->
            var empty=0; val s=StringBuilder()
            for(c in 0..7) { val x=b[r*8+c]; if(x=='.') empty++ else { if(empty>0){s.append(empty);empty=0};s.append(x) } }
            if(empty>0)s.append(empty);s.toString()
        }.joinToString("/")
        return "$rows ${if(turn=="WHITE")"w" else "b"} ${castle.ifEmpty{"-"}} ${if(ep<0)"-" else algebraic(ep)} $half $full"
    }
    fun pieceAt(i:Int): Pair<String,String>? {
        if(i !in 0..63 || b[i]=='.') return null
        return (if(b[i].isUpperCase()) "WHITE" else "BLACK") to symbol(b[i])
    }
    private fun symbol(c:Char)=when(c.lowercaseChar()) {'k'->if(c.isUpperCase())"♔" else "♚";'q'->if(c.isUpperCase())"♕" else "♛";'r'->if(c.isUpperCase())"♖" else "♜";'b'->if(c.isUpperCase())"♗" else "♝";'n'->if(c.isUpperCase())"♘" else "♞";'p'->if(c.isUpperCase())"♙" else "♟";else->""}
    fun legalMovesFrom(from:Int): List<Pair<Int,Int>> = legalMoves().filter { it.first==from }
    private fun side(c:Char)=if(c.isUpperCase())"WHITE" else "BLACK"
    private fun own(c:Char)=c!='.' && side(c)==turn
    private fun enemy(c:Char)=c!='.' && side(c)!=turn
    private fun pseudo(): List<Triple<Int,Int,Char?>> {
        val out= mutableListOf<Triple<Int,Int,Char?>>()
        fun add(f:Int,t:Int,p:Char?=null){ if(t in 0..63 && (b[t]=='.'||enemy(b[t]))) out.add(Triple(f,t,p)) }
        for(f in 0..63) {
            val pc=b[f]; if(!own(pc)) continue
            val r=f/8; val c=f%8
            when(pc.lowercaseChar()) {
                'p' -> {
                    val d=if(pc.isUpperCase())-1 else 1
                    val one=f+d*8
                    if(one in 0..63 && b[one]=='.') {
                        if(one/8==0 || one/8==7) "qrbn".forEach { add(f,one,if(pc.isUpperCase())it.uppercaseChar() else it) } else add(f,one)
                        val two=f+d*16
                        if((r==6&&d==-1 || r==1&&d==1) && b[two]=='.') add(f,two)
                    }
                    for(dc in listOf(-1,1)) { val nc=c+dc; val t=f+d*8+dc
                        if(nc in 0..7 && t in 0..63 && (enemy(b[t])||t==ep)) {
                            if(t/8==0||t/8==7) "qrbn".forEach { add(f,t,if(pc.isUpperCase())it.uppercaseChar() else it) } else add(f,t)
                        }
                    }
                }
                'n' -> listOf(-2 to -1,-2 to 1,-1 to -2,-1 to 2,1 to -2,1 to 2,2 to -1,2 to 1).forEach { (dr,dc)-> if(r+dr in 0..7&&c+dc in 0..7)add(f,(r+dr)*8+c+dc) }
                'k' -> for(dr in -1..1)for(dc in -1..1)if((dr!=0||dc!=0)&&r+dr in 0..7&&c+dc in 0..7)add(f,(r+dr)*8+c+dc)
                'b','r','q' -> {
                    val dirs= mutableListOf<Pair<Int,Int>>()
                    if(pc.lowercaseChar()!='r') dirs.addAll(listOf(-1 to -1,-1 to 1,1 to -1,1 to 1))
                    if(pc.lowercaseChar()!='b') dirs.addAll(listOf(-1 to 0,1 to 0,0 to -1,0 to 1))
                    dirs.forEach { (dr,dc)-> var rr=r+dr;var cc=c+dc
                        while(rr in 0..7&&cc in 0..7){ val t=rr*8+cc;if(b[t]=='.')out.add(Triple(f,t,null)) else {if(enemy(b[t]))out.add(Triple(f,t,null));break};rr+=dr;cc+=dc }
                    }
                }
            }
        }
        // Castling: king/rook rights, empty path and unattacked transit squares.
        val king=if(turn=="WHITE")'K' else 'k'; val home=if(turn=="WHITE")60 else 4
        if(b[home]==king && !inCheck(turn)) {
            val (kRight,qRight)=if(turn=="WHITE")("K" to "Q") else ("k" to "q")
            if(castle.contains(kRight)&&b[home+1]=='.'&&b[home+2]=='.'&&b[home+3]==(if(turn=="WHITE")'R' else 'r')&&!attacked(home+1,opposite(turn))&&!attacked(home+2,opposite(turn))) out.add(Triple(home,home+2,null))
            if(castle.contains(qRight)&&b[home-1]=='.'&&b[home-2]=='.'&&b[home-3]=='.'&&b[home-4]==(if(turn=="WHITE")'R' else 'r')&&!attacked(home-1,opposite(turn))&&!attacked(home-2,opposite(turn))) out.add(Triple(home,home-2,null))
        }
        return out
    }
    private fun opposite(s:String)=if(s=="WHITE")"BLACK" else "WHITE"
    private fun attacked(sq:Int, by:String):Boolean {
        val r=sq/8;val c=sq%8
        val pawnRow=if(by=="WHITE")r+1 else r-1
        for(dc in listOf(-1,1))if(pawnRow in 0..7&&c+dc in 0..7){val p=b[pawnRow*8+c+dc];if(p.lowercaseChar()=='p'&&p!='.'&&side(p)==by)return true}
        for((dr,dc) in listOf(-2 to -1,-2 to 1,-1 to -2,-1 to 2,1 to -2,1 to 2,2 to -1,2 to 1))if(r+dr in 0..7&&c+dc in 0..7){val p=b[(r+dr)*8+c+dc];if(p.lowercaseChar()=='n'&&p!='.'&&side(p)==by)return true}
        for(dr in -1..1)for(dc in -1..1)if(dr!=0||dc!=0){val rr=r+dr;val cc=c+dc;if(rr in 0..7&&cc in 0..7){val p=b[rr*8+cc];if(p.lowercaseChar()=='k'&&p!='.'&&side(p)==by)return true}}
        for((dr,dc,types) in listOf(Triple(-1,0,"rq"),Triple(1,0,"rq"),Triple(0,-1,"rq"),Triple(0,1,"rq"),Triple(-1,-1,"bq"),Triple(-1,1,"bq"),Triple(1,-1,"bq"),Triple(1,1,"bq"))){var rr=r+dr;var cc=c+dc;while(rr in 0..7&&cc in 0..7){val p=b[rr*8+cc];if(p!='.'){if(side(p)==by&&p.lowercaseChar() in types)return true;break};rr+=dr;cc+=dc}}
        return false
    }
    private fun inCheck(s:String):Boolean {
        val king=if(s=="WHITE")'K' else 'k';val k=b.indexOf(king);return k<0||attacked(k,opposite(s))
    }
    fun legalMoves():List<Pair<Int,Int>> {
        val moves=pseudo(); val result= mutableListOf<Pair<Int,Int>>()
        for((f,t,p) in moves){val snap=b.copyOf();val oldTurn=turn;applyRaw(f,t,p);if(!inCheck(oldTurn))result.add(f to t);b=snap;turn=oldTurn}
        return result
    }
    private fun applyRaw(f:Int,t:Int,p:Char?) {
        val pc=b[f]; b[t]=p?:pc;b[f]='.'
        if(pc.lowercaseChar()=='p'&&t==ep&&f%8!=t%8&&b[t+(if(pc.isUpperCase())8 else -8)]=='.')b[t+(if(pc.isUpperCase())8 else -8)]='.'
        if(pc.lowercaseChar()=='k'&&kotlin.math.abs(t-f)==2){if(t>f){b[f+1]=b[f+3];b[f+3]='.'}else{b[f-1]=b[f-4];b[f-4]='.'}}
    }
    fun move(from:Int,to:Int,promotion:Char?=null):String? {
        val options=legalMoves().filter{it.first==from&&it.second==to};if(options.isEmpty())return null
        val chosen=if(options.size>1) options.firstOrNull { (f,t,p)->p?.lowercaseChar()==(promotion?:'q').lowercaseChar() }?:options.first() else options.first()
        val pc=b[from];val captured=b[to];val uci=algebraic(from)+algebraic(to)+(chosen.third?.lowercaseChar()?.toString()?:if(pc.lowercaseChar()=='p'&&to/8 in listOf(0,7))"q" else "")
        val oldEp=ep; ep=-1
        if(pc.lowercaseChar()=='p'&&kotlin.math.abs(to-from)==16)ep=(from+to)/2
        if(pc.lowercaseChar()=='p'||captured!='.')half=0 else half++
        if(pc=='K')castle=castle.replace("K","").replace("Q","")
        if(pc=='k')castle=castle.replace("k","").replace("q","")
        if(from==63||to==63)castle=castle.replace("K","");if(from==56||to==56)castle=castle.replace("Q","")
        if(from==7||to==7)castle=castle.replace("k","");if(from==0||to==0)castle=castle.replace("q","")
        applyRaw(from,to,chosen.third)
        if(turn=="BLACK")full++
        turn=opposite(turn);last=uci
        val key=fen().substringBeforeLast(" ")
        repetitions[key]=(repetitions[key]?:0)+1
        return uci
    }
    fun result():String {
        val legal=legalMoves()
        if(legal.isEmpty())return if(inCheck(turn))"Schachmatt – ${opposite(turn)} gewinnt." else "Patt – Remis."
        if(half>=100)return "Remis durch 50-Züge-Regel."
        if(repetitions.values.any{it>=3})return "Remis durch dreifache Stellungswiederholung."
        val pieces=b.filter{it!='.'}
        if(pieces.count{it.lowercaseChar()=='k'}==2 && pieces.none{it.lowercaseChar() in "pqr"})return "Remis – unzureichendes Material."
        return if(inCheck(turn))"Schach!" else ""
    }
}
