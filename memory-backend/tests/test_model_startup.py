import unittest
from unittest.mock import Mock, patch

import app


class ModelStartupTest(unittest.IsolatedAsyncioTestCase):
    async def test_lazy_startup_and_health_never_load_model(self):
        with patch.multiple(app, API_TOKEN="", REQUIRE_AUTH=False, WARM_EMBEDDINGS_ON_STARTUP=False,
                            _model=None), patch.object(app, "initialize") as initialize, \
                patch.object(app, "model") as model:
            async with app.lifespan(app.app):
                self.assertEqual("ok", app.health()["status"])
                self.assertIsNone(app.health()["embedding_dimension"])
                self.assertFalse(app.health()["embedding_ready"])
            initialize.assert_called_once()
            model.assert_not_called()

    async def test_explicit_warmup_loads_once_and_health_reports_loaded_dimension(self):
        loaded = Mock()
        loaded.get_sentence_embedding_dimension.return_value = 384

        def load():
            app._model = loaded

        with patch.multiple(app, API_TOKEN="", REQUIRE_AUTH=False, WARM_EMBEDDINGS_ON_STARTUP=True,
                            _model=None), patch.object(app, "initialize"), \
                patch.object(app, "model", side_effect=load) as model:
            async with app.lifespan(app.app):
                self.assertTrue(app.health()["embedding_ready"])
                self.assertEqual(384, app.health()["embedding_dimension"])
            model.assert_called_once()
