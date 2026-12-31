package ee.vance.antimatter.events;

import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.SubscribeEvent;

/** Generated listener set for DispatchMicroBenchTest: guarded, unguarded and cancellable-event listeners. */
@SuppressWarnings("unused")
public final class BenchListeners {
    public static final class Stage {
        public static final Stage S0 = new Stage();
        public static final Stage S1 = new Stage();
        public static final Stage S2 = new Stage();
        public static final Stage S3 = new Stage();
        public static final Stage S4 = new Stage();
        public static final Stage S5 = new Stage();
        public static final Stage S6 = new Stage();
        public static final Stage S7 = new Stage();
    }

    public static final class StageEv extends Event {
        private final Stage stage;

        public StageEv(Stage s) {
            stage = s;
        }

        public Stage getStage() {
            return stage;
        }
    }

    public static final class LayerEv extends Event implements ICancellableEvent {
        private final String name;

        public LayerEv(String n) {
            name = n;
        }

        public String getName() {
            return name;
        }
    }

    public static long sink;

    @SubscribeEvent
    public static void stage0(StageEv e) {
        if (e.getStage() != Stage.S0) {
            return;
        }
        sink += 1;
    }

    @SubscribeEvent
    public static void stage1(StageEv e) {
        if (e.getStage() != Stage.S1) {
            return;
        }
        sink += 2;
    }

    @SubscribeEvent
    public static void stage2(StageEv e) {
        if (e.getStage() != Stage.S2) {
            return;
        }
        sink += 3;
    }

    @SubscribeEvent
    public static void stage3(StageEv e) {
        if (e.getStage() != Stage.S3) {
            return;
        }
        sink += 4;
    }

    @SubscribeEvent
    public static void stage4(StageEv e) {
        if (e.getStage() != Stage.S4) {
            return;
        }
        sink += 5;
    }

    @SubscribeEvent
    public static void stage5(StageEv e) {
        if (e.getStage() != Stage.S5) {
            return;
        }
        sink += 6;
    }

    @SubscribeEvent
    public static void stage6(StageEv e) {
        if (e.getStage() != Stage.S6) {
            return;
        }
        sink += 7;
    }

    @SubscribeEvent
    public static void stage7(StageEv e) {
        if (e.getStage() != Stage.S7) {
            return;
        }
        sink += 8;
    }

    @SubscribeEvent
    public static void stage8(StageEv e) {
        if (e.getStage() != Stage.S0) {
            return;
        }
        sink += 9;
    }

    @SubscribeEvent
    public static void stage9(StageEv e) {
        if (e.getStage() != Stage.S1) {
            return;
        }
        sink += 10;
    }

    @SubscribeEvent
    public static void stage10(StageEv e) {
        if (e.getStage() != Stage.S2) {
            return;
        }
        sink += 11;
    }

    @SubscribeEvent
    public static void stage11(StageEv e) {
        if (e.getStage() != Stage.S3) {
            return;
        }
        sink += 12;
    }

    @SubscribeEvent
    public static void stage12(StageEv e) {
        if (e.getStage() != Stage.S4) {
            return;
        }
        sink += 13;
    }

    @SubscribeEvent
    public static void stage13(StageEv e) {
        if (e.getStage() != Stage.S5) {
            return;
        }
        sink += 14;
    }

    @SubscribeEvent
    public static void stage14(StageEv e) {
        if (e.getStage() != Stage.S6) {
            return;
        }
        sink += 15;
    }

    @SubscribeEvent
    public static void stage15(StageEv e) {
        if (e.getStage() != Stage.S7) {
            return;
        }
        sink += 16;
    }

    @SubscribeEvent
    public static void stage16(StageEv e) {
        if (e.getStage() != Stage.S0) {
            return;
        }
        sink += 17;
    }

    @SubscribeEvent
    public static void stage17(StageEv e) {
        if (e.getStage() != Stage.S1) {
            return;
        }
        sink += 18;
    }

    @SubscribeEvent
    public static void stage18(StageEv e) {
        if (e.getStage() != Stage.S2) {
            return;
        }
        sink += 19;
    }

    @SubscribeEvent
    public static void stage19(StageEv e) {
        if (e.getStage() != Stage.S3) {
            return;
        }
        sink += 20;
    }

    @SubscribeEvent
    public static void stage20(StageEv e) {
        if (e.getStage() != Stage.S4) {
            return;
        }
        sink += 21;
    }

    @SubscribeEvent
    public static void stage21(StageEv e) {
        if (e.getStage() != Stage.S5) {
            return;
        }
        sink += 22;
    }

    @SubscribeEvent
    public static void stage22(StageEv e) {
        if (e.getStage() != Stage.S6) {
            return;
        }
        sink += 23;
    }

    @SubscribeEvent
    public static void stage23(StageEv e) {
        if (e.getStage() != Stage.S7) {
            return;
        }
        sink += 24;
    }

    @SubscribeEvent
    public static void stage24(StageEv e) {
        if (e.getStage() != Stage.S0) {
            return;
        }
        sink += 25;
    }

    @SubscribeEvent
    public static void stage25(StageEv e) {
        if (e.getStage() != Stage.S1) {
            return;
        }
        sink += 26;
    }

    @SubscribeEvent
    public static void stage26(StageEv e) {
        if (e.getStage() != Stage.S2) {
            return;
        }
        sink += 27;
    }

    @SubscribeEvent
    public static void stage27(StageEv e) {
        if (e.getStage() != Stage.S3) {
            return;
        }
        sink += 28;
    }

    @SubscribeEvent
    public static void stage28(StageEv e) {
        if (e.getStage() != Stage.S4) {
            return;
        }
        sink += 29;
    }

    @SubscribeEvent
    public static void stage29(StageEv e) {
        if (e.getStage() != Stage.S5) {
            return;
        }
        sink += 30;
    }

    @SubscribeEvent
    public static void stage30(StageEv e) {
        if (e.getStage() != Stage.S6) {
            return;
        }
        sink += 31;
    }

    @SubscribeEvent
    public static void stage31(StageEv e) {
        if (e.getStage() != Stage.S7) {
            return;
        }
        sink += 32;
    }

    @SubscribeEvent
    public static void any0(StageEv e) {
        sink ^= 7;
    }

    @SubscribeEvent
    public static void any1(StageEv e) {
        sink ^= 8;
    }

    @SubscribeEvent
    public static void any2(StageEv e) {
        sink ^= 9;
    }

    @SubscribeEvent
    public static void any3(StageEv e) {
        sink ^= 10;
    }

    @SubscribeEvent
    public static void any4(StageEv e) {
        sink ^= 11;
    }

    @SubscribeEvent
    public static void any5(StageEv e) {
        sink ^= 12;
    }

    @SubscribeEvent
    public static void any6(StageEv e) {
        sink ^= 13;
    }

    @SubscribeEvent
    public static void any7(StageEv e) {
        sink ^= 14;
    }

    @SubscribeEvent
    public static void any8(StageEv e) {
        sink ^= 15;
    }

    @SubscribeEvent
    public static void any9(StageEv e) {
        sink ^= 16;
    }

    @SubscribeEvent
    public static void any10(StageEv e) {
        sink ^= 17;
    }

    @SubscribeEvent
    public static void any11(StageEv e) {
        sink ^= 18;
    }

    @SubscribeEvent
    public static void any12(StageEv e) {
        sink ^= 19;
    }

    @SubscribeEvent
    public static void any13(StageEv e) {
        sink ^= 20;
    }

    @SubscribeEvent
    public static void any14(StageEv e) {
        sink ^= 21;
    }

    @SubscribeEvent
    public static void any15(StageEv e) {
        sink ^= 22;
    }

    @SubscribeEvent
    public static void layer0(LayerEv e) {
        if (!e.getName().equals("layer0")) {
            return;
        }
        sink += 3;
    }

    @SubscribeEvent
    public static void layer1(LayerEv e) {
        if (!e.getName().equals("layer1")) {
            return;
        }
        sink += 4;
    }

    @SubscribeEvent
    public static void layer2(LayerEv e) {
        if (!e.getName().equals("layer2")) {
            return;
        }
        sink += 5;
    }

    @SubscribeEvent
    public static void layer3(LayerEv e) {
        if (!e.getName().equals("layer3")) {
            return;
        }
        sink += 6;
    }

    @SubscribeEvent
    public static void layer4(LayerEv e) {
        if (!e.getName().equals("layer4")) {
            return;
        }
        sink += 7;
    }

    @SubscribeEvent
    public static void layer5(LayerEv e) {
        if (!e.getName().equals("layer5")) {
            return;
        }
        sink += 8;
    }

    @SubscribeEvent
    public static void layer6(LayerEv e) {
        if (!e.getName().equals("layer6")) {
            return;
        }
        sink += 9;
    }

    @SubscribeEvent
    public static void layer7(LayerEv e) {
        if (!e.getName().equals("layer7")) {
            return;
        }
        sink += 10;
    }

    @SubscribeEvent
    public static void layer8(LayerEv e) {
        if (!e.getName().equals("layer8")) {
            return;
        }
        sink += 11;
    }

    @SubscribeEvent
    public static void layer9(LayerEv e) {
        if (!e.getName().equals("layer9")) {
            return;
        }
        sink += 12;
    }

    @SubscribeEvent
    public static void layer10(LayerEv e) {
        if (!e.getName().equals("layer10")) {
            return;
        }
        sink += 13;
    }

    @SubscribeEvent
    public static void layer11(LayerEv e) {
        if (!e.getName().equals("layer11")) {
            return;
        }
        sink += 14;
    }

    @SubscribeEvent
    public static void layer12(LayerEv e) {
        if (!e.getName().equals("layer0")) {
            return;
        }
        sink += 15;
    }

    @SubscribeEvent
    public static void layer13(LayerEv e) {
        if (!e.getName().equals("layer1")) {
            return;
        }
        sink += 16;
    }

    @SubscribeEvent
    public static void layer14(LayerEv e) {
        if (!e.getName().equals("layer2")) {
            return;
        }
        sink += 17;
    }

    @SubscribeEvent
    public static void layer15(LayerEv e) {
        if (!e.getName().equals("layer3")) {
            return;
        }
        sink += 18;
    }

    @SubscribeEvent
    public static void layer16(LayerEv e) {
        if (!e.getName().equals("layer4")) {
            return;
        }
        sink += 19;
    }

    @SubscribeEvent
    public static void layer17(LayerEv e) {
        if (!e.getName().equals("layer5")) {
            return;
        }
        sink += 20;
    }

    @SubscribeEvent
    public static void layer18(LayerEv e) {
        if (!e.getName().equals("layer6")) {
            return;
        }
        sink += 21;
    }

    @SubscribeEvent
    public static void layer19(LayerEv e) {
        if (!e.getName().equals("layer7")) {
            return;
        }
        sink += 22;
    }

    @SubscribeEvent
    public static void layer20(LayerEv e) {
        if (!e.getName().equals("layer8")) {
            return;
        }
        sink += 23;
    }

    @SubscribeEvent
    public static void layer21(LayerEv e) {
        if (!e.getName().equals("layer9")) {
            return;
        }
        sink += 24;
    }

    @SubscribeEvent
    public static void layer22(LayerEv e) {
        if (!e.getName().equals("layer10")) {
            return;
        }
        sink += 25;
    }

    @SubscribeEvent
    public static void layer23(LayerEv e) {
        if (!e.getName().equals("layer11")) {
            return;
        }
        sink += 26;
    }
}
