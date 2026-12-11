package msr3.railmod.client.people;

import msr3.railmod.people.PassengerEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.ResourceLocation;

/** Passengers wear the game's own default player skins. */
public final class PassengerRenderer
		extends HumanoidMobRenderer<PassengerEntity, PassengerRenderer.State, HumanoidModel<PassengerRenderer.State>> {
	static final class State extends HumanoidRenderState {
		int skin;
	}

	private static final String[] SKINS = {"steve", "alex", "ari", "efe", "kai", "makena", "noor", "sunny", "zuri"};

	public PassengerRenderer(EntityRendererProvider.Context context) {
		super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), 0.4f);
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(PassengerEntity entity, State state, float partialTick) {
		super.extractRenderState(entity, state, partialTick);
		state.skin = entity.skin();
	}

	@Override
	public ResourceLocation getTextureLocation(State state) {
		return ResourceLocation.withDefaultNamespace("textures/entity/player/wide/" + SKINS[state.skin % SKINS.length] + ".png");
	}
}
