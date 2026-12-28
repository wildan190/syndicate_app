defmodule SyndicCoreWeb.Router do
  use SyndicCoreWeb, :router

  pipeline :api do
    plug :accepts, ["json"]
  end

  pipeline :authenticated do
    plug SyndicCoreWeb.Plugs.AuthPlug
  end

  scope "/api", SyndicCoreWeb do
    pipe_through :api

    get "/health", HealthController, :check
    post "/auth/register", AuthController, :register
    post "/auth/login", AuthController, :login
  end

  scope "/api", SyndicCoreWeb do
    pipe_through [:api, :authenticated]

    # Profile & Presence
    get "/profile", ProfileController, :show
    patch "/profile", ProfileController, :update
    put "/device/fcm-token", DeviceController, :register_fcm_token

    # Privacy settings (daftar pengecualian per-kontak)
    put "/privacy/exceptions", PrivacyController, :update_exceptions

    # PIN Networking
    get "/pin/lookup/:pin", PinController, :lookup
    get "/contacts", PinController, :list_contacts
    post "/contacts/request", PinController, :request_contact
    post "/contacts/:id/accept", PinController, :accept_contact
    delete "/contacts/:id", PinController, :delete
    post "/contacts/:id/block", PinController, :block
    post "/contacts/:id/unblock", PinController, :unblock

    # Circles = chat GRUP (maks 30 anggota). Chat 2 orang memakai /api/directs.
    get "/circles", CircleController, :index
    post "/circles", CircleController, :create
    post "/circles/:circle_id/members", CircleController, :add_member
    delete "/circles/:circle_id", CircleController, :delete

    # Direct chats (percakapan 2 orang, terpisah dari circles)
    get "/directs", DirectsController, :index
    post "/directs", DirectsController, :create
    delete "/directs/:id", DirectsController, :delete

    # Ephemeral Relay & PING!!! (grup lewat /circles, pribadi lewat /directs)
    get "/circles/:circle_id/messages", RelayController, :index
    post "/circles/:circle_id/messages", RelayController, :send_message
    post "/circles/:circle_id/ping", RelayController, :ping
    get "/directs/:direct_id/messages", RelayController, :index
    post "/directs/:direct_id/messages", RelayController, :send_message
    post "/directs/:direct_id/ping", RelayController, :ping
    post "/messages/:message_id/ack", RelayController, :ack
    delete "/messages/:message_id", RelayController, :delete

    # Private Feed
    get "/feed", FeedController, :index
    post "/feed", FeedController, :create
    post "/feed/:post_id/like", FeedController, :toggle_like

    # Moments = stories 24 jam, terbatas ke diri sendiri dan accepted contacts
    get "/moments", MomentsController, :index
    post "/moments", MomentsController, :create
    post "/moments/:id/view", MomentsController, :view
    get "/moments/:id/views", MomentsController, :viewers
    delete "/moments/:id", MomentsController, :delete

    # Explicit story aliases used by the story rail and viewer sheet.
    get "/stories", MomentsController, :index
    post "/stories", MomentsController, :create
    post "/stories/:id/view", MomentsController, :view
    get "/stories/:id/views", MomentsController, :viewers
    delete "/stories/:id", MomentsController, :delete

    # Media Object Storage (Nevacloud S3)
    post "/media/upload", MediaController, :upload
    get "/media/object/*key", MediaController, :download

    # Voice note: presigned URL (klien <-> object storage langsung, E2EE)
    post "/media/presign/upload", MediaController, :presign_upload
    post "/media/presign/download", MediaController, :presign_download
  end
end
