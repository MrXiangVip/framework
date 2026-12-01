package com.packages.windward;

/** Exploration discoveries and the region completion summary. */
final class MountainJourney {
    static final double[][] ROUTE={{0,12},{1,-2},{4,-21},{15,-25}};
    static final String[] NAMES={"营地","林间路标","山脊岔口","风塔山脚"};
    int stage=1;
    static final double CACHE_X=-17,CACHE_Z=-23;
    boolean runeRead,summit,treasure,complete,summaryOpen,villageFound;
    double completedAt;
    double noticeUntil;
    String notice="";
    private boolean ruinsSeen,creekSeen,shoreSeen,oceanSeen;
    void reset(){ruinsSeen=creekSeen=shoreSeen=oceanSeen=false;stage=1;runeRead=summit=treasure=complete=summaryOpen=villageFound=false;completedAt=0;noticeUntil=0;notice="";}
    boolean arrived(){return stage==ROUTE.length;}
    double targetX(){return ROUTE[Math.min(stage,ROUTE.length-1)][0];}
    double targetZ(){return ROUTE[Math.min(stage,ROUTE.length-1)][1];}
    double guideX(MountainWorld w){
        if(complete)return 15;
        if(arrived()||treasure){
            if(w.combat.enemyHealth>0)return MountainCombat.HOME_X;
            return w.puzzle.powered?MountainPuzzle.TERMINAL_X:MountainPuzzle.X;
        }
        return summit&&!treasure?CACHE_X:targetX();
    }
    double guideZ(MountainWorld w){
        if(complete)return -25;
        if(arrived()||treasure){
            if(w.combat.enemyHealth>0)return MountainCombat.HOME_Z;
            if(w.puzzle.powered)return MountainPuzzle.TERMINAL_Z;
            return w.puzzle.pushing?MountainPuzzle.PLATE_Z:w.puzzle.stoneZ;
        }
        return summit&&!treasure?CACHE_Z:targetZ();
    }
    String objective(MountainWorld w){
        if(complete)return "山谷初行完成 · 可继续自由探索";
        if(arrived()||treasure){
            if(w.combat.enemyHealth>0)return "平息山路上的守卫";
            return w.puzzle.powered?"前往塔旁石台 · 激活风塔":"将东侧石块推上圆盘";
        }
        return summit?"从岩台滑翔 · 寻找西北方的遗物":"沿山路前往"+NAMES[stage];
    }
    void update(MountainWorld w){
        if(!oceanSeen&&OceanBiome.ocean(w.x,w.z)&&MountainWorld.ground(w.x,w.z)<MountainPlanet.WATER+2){oceanSeen=true;tell(w,"发现远洋海湾：游到开阔水面按 E 放下折叠艇，探索远方大陆与群岛。",8);}
        if(!ruinsSeen&&Math.hypot(w.x-ExpeditionBiome.RUIN_X,w.z-ExpeditionBiome.RUIN_Z)<10){ruinsSeen=true;tell(w,"发现草甸古迹：石拱门后的神龛留下了通往溪谷的线索。",7);}
        if(!creekSeen&&Math.hypot(w.x-ExpeditionBiome.BRIDGE_X,w.z-ExpeditionBiome.BRIDGE_Z)<17){creekSeen=true;tell(w,"发现听泉溪谷：木桥跨过溪水，瀑布声从西侧传来。",7);}
        if(!shoreSeen&&MountainPlanet.distance(w.x,w.z,150,-130)<100&&ExpeditionBiome.material(w.x,w.z)==3){shoreSeen=true;tell(w,"发现椰风浅岸：棕榈林外是湖泊；继续向外探索，可以找到通往大洋的海湾。",7);}
        if(!villageFound&&w.grounded&&Math.hypot(w.x-MountainVillage.X,w.z-MountainVillage.Z)<18){
            villageFound=true;tell(w,"发现风栖林村：木料区的工人正在劳作，井水可以恢复体力。",7);
        }
        if(!complete&&!arrived()&&w.grounded&&Math.hypot(w.x-targetX(),w.z-targetZ())<3){
            stage++;notice=arrived()?"发现古老风塔：东侧石轨似乎连接着塔旁石台。":stage==2?"穿过林间，前方山路通向山脊。":"抵达山脊。岔路旁似乎有一块古老符文石。";
            noticeUntil=w.time+6;
        }
    }
    void tell(MountainWorld w,String text,double seconds){notice=text;noticeUntil=w.time+seconds;}
    boolean nearWell(MountainWorld w){return w.grounded&&Math.hypot(w.x+31,w.z-25)<2.6;}
    boolean nearCache(MountainWorld w){return w.grounded&&Math.hypot(w.x-CACHE_X,w.z-CACHE_Z)<2.4;}
    boolean nearRune(MountainWorld w){return w.grounded&&Math.hypot(w.x-w.rune.x,w.z-w.rune.z)<3;}
    void interact(MountainWorld w){
        if(w.paused)return;
        if(Math.hypot(w.x-ExpeditionBiome.RUIN_X-6,w.z-ExpeditionBiome.RUIN_Z+6)<2.4){tell(w,"神龛石刻：向东北越过木桥，沿水声寻找椰林与湖泊。",7);return;}
        if(nearWell(w)){w.stamina=100;tell(w,"饮用清凉的井水，体力已恢复。",4);return;}
        if(nearCache(w)){if(!treasure){treasure=true;tell(w,"获得：风之印记。山谷隐藏的遗物已找到！",8);}return;}
        if(!nearRune(w))return;
        runeRead=true;notice="石刻：攀上西侧岩台，乘风寻找遗物。";noticeUntil=w.time+7;
    }
    static double pathX(double z){
        for(int i=0;i<ROUTE.length-1;i++)if(z>=ROUTE[i+1][1]){
            double t=Math.max(0,Math.min(1,(ROUTE[i][1]-z)/(ROUTE[i][1]-ROUTE[i+1][1])));
            t=t*t*(3-2*t);return ROUTE[i][0]+(ROUTE[i+1][0]-ROUTE[i][0])*t;
        }
        return ROUTE[ROUTE.length-1][0];
    }
}
