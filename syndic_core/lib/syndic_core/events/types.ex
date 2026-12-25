defmodule SyndicCore.Events.Types do
  @moduledoc """
  Canonical domain event types and schema versions for Syndic Messenger.
  """

  @schema_version 1

  # Accounts & Auth
  @user_registered "accounts.user_registered"
  @user_authenticated "accounts.user_authenticated"
  @auth_login_failed "auth.login_failed"

  # Profiles & Presence
  @profile_updated "profiles.profile_updated"
  @presence_changed "profiles.presence_changed"

  # PIN Networking
  @pin_lookup "pin.lookup"
  @contact_requested "pin.contact_requested"
  @contact_accepted "pin.contact_accepted"

  # Circles
  @circle_created "circle.created"
  @circle_member_added "circle.member_added"

  # Relay (Chat & PING!!!)
  @message_sent "relay.message_sent"
  @message_acked "relay.message_acked"
  @message_deleted "relay.message_deleted"
  @ping_dispatched "relay.ping_dispatched"

  # Private Feed
  @feed_published "feed.post_published"

  def schema_version, do: @schema_version

  def user_registered, do: @user_registered
  def user_authenticated, do: @user_authenticated
  def auth_login_failed, do: @auth_login_failed

  def profile_updated, do: @profile_updated
  def presence_changed, do: @presence_changed

  def pin_lookup, do: @pin_lookup
  def contact_requested, do: @contact_requested
  def contact_accepted, do: @contact_accepted

  def circle_created, do: @circle_created
  def circle_member_added, do: @circle_member_added

  def message_sent, do: @message_sent
  def message_acked, do: @message_acked
  def message_deleted, do: @message_deleted
  def ping_dispatched, do: @ping_dispatched

  def feed_published, do: @feed_published

  def all do
    [
      @user_registered,
      @user_authenticated,
      @auth_login_failed,
      @profile_updated,
      @presence_changed,
      @pin_lookup,
      @contact_requested,
      @contact_accepted,
      @circle_created,
      @circle_member_added,
      @message_sent,
      @message_acked,
      @message_deleted,
      @ping_dispatched,
      @feed_published
    ]
  end
end
