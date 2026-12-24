import {
  Utensils,
  ShoppingBag,
  Bus,
  House,
  Smartphone,
  Ticket,
  HeartPulse,
  Baby,
  BookOpen,
  BriefcaseBusiness,
  Camera,
  Car,
  Coffee,
  Dumbbell,
  Gamepad2,
  Gift,
  GraduationCap,
  Heart,
  Leaf,
  Music,
  PawPrint,
  Plane,
  Shapes,
  ShoppingCart,
  Wallet,
} from '@lucide/vue'

const defaults = {
  식비: Utensils,
  쇼핑: ShoppingBag,
  교통: Bus,
  '주거·공과금': House,
  '통신·구독': Smartphone,
  여가: Ticket,
  건강: HeartPulse,
}

export function parentIcon(item) {
  return item.custom ? categoryIcons[item.iconKey]?.icon || Shapes : defaults[item.name] || Shapes
}

// API에는 컴포넌트 대신 CategoryIcon과 일치하는 키만 보낸다.
export const categoryIcons = {
  SHAPES: { label: '기본', icon: Shapes },
  PAW: { label: '발바닥', icon: PawPrint },
  BOOK: { label: '책', icon: BookOpen },
  GRADUATION: { label: '교육', icon: GraduationCap },
  COFFEE: { label: '커피', icon: Coffee },
  PLANE: { label: '여행', icon: Plane },
  CAR: { label: '자동차', icon: Car },
  GIFT: { label: '선물', icon: Gift },
  WORK: { label: '업무', icon: BriefcaseBusiness },
  BABY: { label: '육아', icon: Baby },
  FITNESS: { label: '운동', icon: Dumbbell },
  MUSIC: { label: '음악', icon: Music },
  GAME: { label: '게임', icon: Gamepad2 },
  WALLET: { label: '지갑', icon: Wallet },
  HEART: { label: '하트', icon: Heart },
  LEAF: { label: '자연', icon: Leaf },
  CART: { label: '장보기', icon: ShoppingCart },
  CAMERA: { label: '사진', icon: Camera },
}
