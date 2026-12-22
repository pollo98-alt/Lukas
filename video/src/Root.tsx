import { Composition } from "remotion";
import { DURACION_TOTAL, Promo } from "./Promo";

export const RemotionRoot: React.FC = () => {
  return (
    <>
      {/* Video publicitario vertical 9:16 para TikTok, Reels y Shorts */}
      <Composition
        id="LukasPromo"
        component={Promo}
        durationInFrames={DURACION_TOTAL}
        fps={30}
        width={1080}
        height={1920}
      />
    </>
  );
};
