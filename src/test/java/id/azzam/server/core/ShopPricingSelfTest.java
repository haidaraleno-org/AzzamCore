package id.azzam.server.core;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Dependency-free integrity test for Build 11 EconomyShopGUI buy/sell balancing. */
public final class ShopPricingSelfTest {
    private static final Pattern PRICE = Pattern.compile("^\\s*(buy|sell)\\s*:\\s*([-+]?(?:\\d+(?:\\.\\d*)?|\\.\\d+))(?:\\s*(?:#.*)?)$", Pattern.MULTILINE);
    private static final Pattern ITEM = Pattern.compile("^      [A-Za-z0-9_]+:\\s*$");
    private static final Pattern MATERIAL = Pattern.compile("^        material:\\s*([A-Za-z0-9_]+)\\s*$");
    private ShopPricingSelfTest() {}
    public static void main(String[] args) throws Exception {
        Path root = (args.length > 0 ? Path.of(args[0]) : Path.of("../replacement-files/plugins/EconomyShopGUI/shops")).toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) throw new IllegalStateException("Required EconomyShopGUI shop overlay is missing: " + root);
        List<Path> files; try (Stream<Path> paths=Files.walk(root)) { files=paths.filter(Files::isRegularFile).filter(p->p.toString().endsWith(".yml")).toList(); }
        int buy=0,sell=0,common=0,ordinary=0,disabled=0; List<String> errors=new ArrayList<>();
        for(Path file:files){ String material=null; BigDecimal currentBuy=null;
            for(String line:Files.readAllLines(file)){
                if(ITEM.matcher(line).matches()){material=null;currentBuy=null;}
                Matcher mm=MATERIAL.matcher(line); if(mm.matches()) material=mm.group(1).toUpperCase();
                Matcher pm=PRICE.matcher(line); if(!pm.matches()) continue;
                BigDecimal value=new BigDecimal(pm.group(2));
                if(pm.group(1).equals("buy")){buy++;currentBuy=value;}
                else {sell++; if(value.signum()<0){disabled++;continue;}
                    if(currentBuy!=null && currentBuy.signum()>0 && currentBuy.compareTo(new BigDecimal("999999999"))!=0){
                        BigDecimal ratio=value.divide(currentBuy,6,java.math.RoundingMode.HALF_UP);
                        if(isCommon(material)){common++; if(ratio.compareTo(new BigDecimal("0.12"))>0) errors.add(file+" common material exceeds 12% resale: "+material+" ratio="+ratio);}
                        else {ordinary++; if(ratio.compareTo(new BigDecimal("0.35"))<0) errors.add(file+" ordinary material below 35% resale: "+material+" ratio="+ratio);}
                    }
                }
            }
        }
        if(files.size()!=22 || buy<1500 || sell<1500 || common<100) errors.add("Unexpected Build 11 shop coverage: files="+files.size()+", buy="+buy+", sell="+sell+", common="+common);
        if(!errors.isEmpty()) throw new IllegalStateException(String.join("\n",errors));
        System.out.printf("AzzamCore Build 11 shop-pricing self-test passed: %d files, %d buy entries, %d sell entries, %d common ≤12%% ratios, %d ordinary ≥35%% ratios, %d disabled sells.%n",files.size(),buy,sell,common,ordinary,disabled);
    }
    private static boolean isCommon(String m){ if(m==null)return false;
        if(List.of("GRASS","SHORT_GRASS","TALL_GRASS","FERN","LARGE_FERN","DEAD_BUSH","DIRT","GRASS_BLOCK","COARSE_DIRT","ROOTED_DIRT","PODZOL","MYCELIUM","COBBLESTONE","MOSSY_COBBLESTONE","STONE","ANDESITE","DIORITE","GRANITE","TUFF","GRAVEL","SAND","RED_SAND","SANDSTONE","MUD","MOSS_BLOCK","CLAY","BAMBOO","SUGAR_CANE","CACTUS","WHEAT","WHEAT_SEEDS","BEETROOT","BEETROOT_SEEDS","CARROT","POTATO","POISONOUS_POTATO",
                "MELON","MELON_SLICE","PUMPKIN","KELP","DRIED_KELP","SWEET_BERRIES","GLOW_BERRIES","COCOA_BEANS","NETHER_WART",
                "RED_MUSHROOM","BROWN_MUSHROOM","MUSHROOM_STEM","MUSHROOM_BLOCK","VINE","GLOW_LICHEN","HANGING_ROOTS","MOSS_CARPET",
                "ROTTEN_FLESH","BONE","STRING","SPIDER_EYE","GUNPOWDER","ARROW","FEATHER","LEATHER","INK_SAC","GLOW_INK_SAC",
                "SLIME_BALL","MAGMA_CREAM","COD","SALMON","TROPICAL_FISH","PUFFERFISH","EGG","CHICKEN","BEEF","PORKCHOP","MUTTON",
                "RABBIT","RABBIT_HIDE","RABBIT_FOOT","HONEYCOMB","HONEY_BOTTLE","BEEHIVE","BEE_NEST").contains(m))return true;
        return m.endsWith("_LOG")||m.endsWith("_WOOD")||m.endsWith("_PLANKS")||m.endsWith("_STAIRS")||m.endsWith("_SLAB")||m.endsWith("_FENCE")||m.endsWith("_FENCE_GATE")||m.endsWith("_LEAVES")||m.endsWith("_SAPLING")||m.endsWith("_SIGN")||m.endsWith("_HANGING_SIGN")||m.endsWith("_DOOR")||m.endsWith("_TRAPDOOR")||m.endsWith("_BUTTON")||m.endsWith("_PRESSURE_PLATE")||m.endsWith("_BOAT")||m.endsWith("_CHEST_BOAT")||m.endsWith("_STEM")||m.endsWith("_HYPHAE")||((m.startsWith("STRIPPED_"))&&(m.endsWith("_LOG")||m.endsWith("_WOOD")||m.endsWith("_STEM")||m.endsWith("_HYPHAE")));
    }
}
